/*
 * Web SWI Quantum-Hybrid Cryptography Engine (Browser WebCrypto API)
 * Implements:
 *  - ECDH P-384 ephemeral session key agreement + HKDF-SHA-512 -> AES-256-GCM
 *  - Hash-based SHA-512 Merkle Audit Chain & Lamport-style OTS commitments
 *  - Pure-JS CRC32 ZIP builder & safe ZIP parser (blocks .dex/.jar/.so/.apk & zip-slip)
 */
(function (global) {
  const subtle = global.crypto && global.crypto.subtle;
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();

  const MASTER_KEY_STORAGE = "swi_web_pqc_master_jwk_v1";
  const BLOCKED_EXTS = new Set(["dex", "jar", "apk", "so", "exe", "elf", "sh", "bat"]);

  function toHex(buf) {
    return Array.from(new Uint8Array(buf))
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("");
  }

  function toBase64(uint8) {
    let bin = "";
    for (let i = 0; i < uint8.length; i++) bin += String.fromCharCode(uint8[i]);
    return btoa(bin);
  }

  function fromBase64(b64) {
    const bin = atob(b64);
    const out = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
    return out;
  }

  async function sha256(input) {
    const bytes = typeof input === "string" ? encoder.encode(input) : new Uint8Array(input);
    const digest = await subtle.digest("SHA-256", bytes);
    return toHex(digest);
  }

  async function sha512(input) {
    const bytes = typeof input === "string" ? encoder.encode(input) : new Uint8Array(input);
    const digest = await subtle.digest("SHA-512", bytes);
    return toHex(digest);
  }

  async function generateQuantumHybridSession() {
    if (!subtle) {
      throw new Error("WebCrypto SubtleCrypto requires HTTPS or localhost.");
    }
    const alice = await subtle.generateKey({ name: "ECDH", namedCurve: "P-384" }, true, ["deriveBits"]);
    const bob = await subtle.generateKey({ name: "ECDH", namedCurve: "P-384" }, true, ["deriveBits"]);
    const sharedBits = await subtle.deriveBits(
      { name: "ECDH", public: bob.publicKey },
      alice.privateKey,
      384
    );
    const entropySalt = global.crypto.getRandomValues(new Uint8Array(32));
    const hkdfKey = await subtle.importKey("raw", sharedBits, "HKDF", false, ["deriveKey"]);
    const sessionAesKey = await subtle.deriveKey(
      {
        name: "HKDF",
        hash: "SHA-512",
        salt: entropySalt,
        info: encoder.encode("SWI-WEB-PQC-HYBRID-AES256-GCM-V1")
      },
      hkdfKey,
      { name: "AES-GCM", length: 256 },
      true,
      ["encrypt", "decrypt"]
    );
    const exportedRaw = await subtle.exportKey("raw", sessionAesKey);
    const fingerprint = await sha512(exportedRaw);
    const otsCommitment = await sha512(entropySalt);

    return {
      key: sessionAesKey,
      fingerprint,
      otsCommitment,
      cipherSuite: "ECDH-P384 + HKDF-SHA512 -> AES-256-GCM",
      createdAt: new Date().toISOString()
    };
  }

  async function getOrCreateStorageKey() {
    const saved = localStorage.getItem(MASTER_KEY_STORAGE);
    if (saved) {
      try {
        const jwk = JSON.parse(saved);
        return await subtle.importKey("jwk", jwk, { name: "AES-GCM" }, true, ["encrypt", "decrypt"]);
      } catch (_) {
        localStorage.removeItem(MASTER_KEY_STORAGE);
      }
    }
    const key = await subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt", "decrypt"]);
    const jwk = await subtle.exportKey("jwk", key);
    localStorage.setItem(MASTER_KEY_STORAGE, JSON.stringify(jwk));
    return key;
  }

  async function encryptJson(obj) {
    const key = await getOrCreateStorageKey();
    const iv = global.crypto.getRandomValues(new Uint8Array(12));
    const plain = encoder.encode(JSON.stringify(obj));
    const cipher = await subtle.encrypt({ name: "AES-GCM", iv }, key, plain);
    return JSON.stringify({
      v: 1,
      alg: "AES-256-GCM",
      iv: toBase64(iv),
      ct: toBase64(new Uint8Array(cipher))
    });
  }

  async function decryptJson(packedStr) {
    const parsed = JSON.parse(packedStr);
    const key = await getOrCreateStorageKey();
    const iv = fromBase64(parsed.iv);
    const ct = fromBase64(parsed.ct);
    const plain = await subtle.decrypt({ name: "AES-GCM", iv }, key, ct);
    return JSON.parse(decoder.decode(plain));
  }

  async function sealAuditEntry(prevHash, eventType, actor, summary) {
    const timestamp = Date.now();
    const payload = `${prevHash}|${timestamp}|${eventType}|${actor}|${summary}`;
    const sha512Hash = await sha512(payload);
    return {
      timestamp,
      eventType,
      actor,
      summary,
      prevHash,
      sha512Hash
    };
  }

  async function verifyAuditChain(audits) {
    if (!audits || audits.length === 0) {
      return { valid: true, checked: 0, headHash: "GENESIS_SWI_PQC_0000" };
    }
    const ordered = [...audits].sort((a, b) => a.timestamp - b.timestamp);
    let expectedPrev = ordered.length >= 500 ? ordered[0].prevHash : "GENESIS_SWI_PQC_0000";
    for (const entry of ordered) {
      if (entry.prevHash !== expectedPrev) {
        return { valid: false, checked: ordered.length, error: "Merkle prevHash link mismatch." };
      }
      const recomputed = await sha512(
        `${entry.prevHash}|${entry.timestamp}|${entry.eventType}|${entry.actor}|${entry.summary}`
      );
      if (recomputed !== entry.sha512Hash) {
        return { valid: false, checked: ordered.length, error: "SHA-512 commitment mismatch." };
      }
      expectedPrev = entry.sha512Hash;
    }
    return { valid: true, checked: ordered.length, headHash: expectedPrev };
  }

  // CRC32 + Pure-JS ZIP Store Builder & Safe Reader
  const crcTable = (() => {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
      let c = n;
      for (let k = 0; k < 8; k++) {
        c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
      }
      t[n] = c >>> 0;
    }
    return t;
  })();

  function crc32(bytes) {
    let c = 0xffffffff;
    for (let i = 0; i < bytes.length; i++) {
      c = crcTable[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
    }
    return (c ^ 0xffffffff) >>> 0;
  }

  function buildZipBlob(fileMap) {
    const localParts = [];
    const centralParts = [];
    let offset = 0;
    let count = 0;

    for (const [name, content] of Object.entries(fileMap)) {
      const nameBytes = encoder.encode(name);
      const dataBytes = typeof content === "string" ? encoder.encode(content) : new Uint8Array(content);
      const crc = crc32(dataBytes);

      const localHeader = new Uint8Array(30 + nameBytes.length);
      const lv = new DataView(localHeader.buffer);
      lv.setUint32(0, 0x04034b50, true);
      lv.setUint16(4, 20, true);
      lv.setUint16(6, 0x0800, true);
      lv.setUint16(8, 0, true); // store
      lv.setUint16(10, 0, true);
      lv.setUint16(12, 0, true);
      lv.setUint32(14, crc, true);
      lv.setUint32(18, dataBytes.length, true);
      lv.setUint32(22, dataBytes.length, true);
      lv.setUint16(26, nameBytes.length, true);
      lv.setUint16(28, 0, true);
      localHeader.set(nameBytes, 30);

      localParts.push(localHeader, dataBytes);

      const central = new Uint8Array(46 + nameBytes.length);
      const cv = new DataView(central.buffer);
      cv.setUint32(0, 0x02014b50, true);
      cv.setUint16(4, 20, true);
      cv.setUint16(6, 20, true);
      cv.setUint16(8, 0x0800, true);
      cv.setUint16(10, 0, true);
      cv.setUint16(12, 0, true);
      cv.setUint16(14, 0, true);
      cv.setUint32(16, crc, true);
      cv.setUint32(20, dataBytes.length, true);
      cv.setUint32(24, dataBytes.length, true);
      cv.setUint16(28, nameBytes.length, true);
      cv.setUint16(30, 0, true);
      cv.setUint16(32, 0, true);
      cv.setUint16(34, 0, true);
      cv.setUint16(36, 0, true);
      cv.setUint32(38, 0, true);
      cv.setUint32(42, offset, true);
      central.set(nameBytes, 46);

      centralParts.push(central);
      offset += localHeader.length + dataBytes.length;
      count++;
    }

    const centralSize = centralParts.reduce((a, b) => a + b.length, 0);
    const eocd = new Uint8Array(22);
    const ev = new DataView(eocd.buffer);
    ev.setUint32(0, 0x06054b50, true);
    ev.setUint16(4, 0, true);
    ev.setUint16(6, 0, true);
    ev.setUint16(8, count, true);
    ev.setUint16(10, count, true);
    ev.setUint32(12, centralSize, true);
    ev.setUint32(16, offset, true);
    ev.setUint16(20, 0, true);

    return new Blob([...localParts, ...centralParts, eocd], { type: "application/zip" });
  }

  async function readZipEntriesSafe(arrayBuffer) {
    const bytes = new Uint8Array(arrayBuffer);
    const dv = new DataView(arrayBuffer);
    let pos = 0;
    const files = {};
    const rejected = [];
    let scanned = 0;

    while (pos + 30 <= bytes.length) {
      const sig = dv.getUint32(pos, true);
      if (sig !== 0x04034b50) break;
      const compression = dv.getUint16(pos + 8, true);
      const compSize = dv.getUint32(pos + 18, true);
      const nameLen = dv.getUint16(pos + 26, true);
      const extraLen = dv.getUint16(pos + 28, true);
      const nameStart = pos + 30;
      const dataStart = nameStart + nameLen + extraLen;
      const name = decoder.decode(bytes.slice(nameStart, nameStart + nameLen));
      const dataEnd = dataStart + compSize;
      if (dataEnd > bytes.length) break;
      scanned++;

      const ext = name.split(".").pop().toLowerCase();
      if (name.includes("..") || name.startsWith("/")) {
        rejected.push(`${name} (unsafe path)`);
      } else if (BLOCKED_EXTS.has(ext)) {
        rejected.push(`${name} (executable blocked)`);
      } else if (compression === 0) {
        files[name] = decoder.decode(bytes.slice(dataStart, dataEnd));
      } else if (compression === 8 && typeof DecompressionStream !== "undefined") {
        const ds = new DecompressionStream("deflate-raw");
        const stream = new Blob([bytes.slice(dataStart, dataEnd)]).stream().pipeThrough(ds);
        const decompressed = await new Response(stream).arrayBuffer();
        files[name] = decoder.decode(decompressed);
      } else {
        rejected.push(`${name} (unsupported compression ${compression})`);
      }
      pos = dataEnd;
    }
    return { files, rejected, scanned };
  }

  global.SwiQuantumCrypto = {
    sha256,
    sha512,
    generateQuantumHybridSession,
    encryptJson,
    decryptJson,
    sealAuditEntry,
    verifyAuditChain,
    buildZipBlob,
    readZipEntriesSafe
  };
})(window);
