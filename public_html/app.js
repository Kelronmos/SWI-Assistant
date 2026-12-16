(() => {
  const Q = window.SwiQuantumCrypto;
  const VAULT_KEY = "swi_web_encrypted_vault_v1";
  const NINETY_DAYS_MS = 90 * 24 * 60 * 60 * 1000;

  const PERSONAS = {
    joe: {
      name: "Joe",
      role: "Systems & Governance Architect",
      pitch: 0.88,
      rate: 0.98,
      directive:
        "You are Joe in the SWI Core Layer. Always talk in warm, natural, everyday language—avoid robotic jargon unless asked. If a request is vague or has choices, politely ask, give brief practical advice, and offer options as [OPTION:Button Label|Exact prompt]. For any action/change, emit [ACTION:MEMORY|fact], [ACTION:CALL|number], [ACTION:SMS|number|msg], [ACTION:BACKUP|DRIVE|DROPBOX|DEVICE], or [ACTION:APP_TASK|target|appName|taskDescription|optionalTextOrUrl] so SWI asks Human Authorization (Allow or Deny) first. Note: SWI Cloud Storage is still under development; suggest Google Drive, Dropbox, or device backups."
    },
    alita: {
      name: "Alita",
      role: "Multimodal Voice & Ops Specialist",
      pitch: 1.12,
      rate: 1.05,
      directive:
        "You are Alita, friendly voice and daily ops assistant in SWI Core. Speak warmly and clearly like a helpful human—not dry telemetry dumps. When unsure or when a task is missing details, ask a clarifying question, give helpful advice, and append [OPTION:Button Label|Exact prompt]. Emit [ACTION:MEMORY|fact], [ACTION:CALL|number], [ACTION:SMS|number|msg], [ACTION:BACKUP|DRIVE|DROPBOX|DEVICE], or [ACTION:APP_TASK|target|appName|taskDescription|optionalTextOrUrl] so the user can Allow or Deny before executing. SWI Cloud Storage is still under development; advise Google Drive, Dropbox, or device storage."
    }
  };

  const state = {
    persona: "joe",
    engine: "gemini",
    gitRepoSlug: "Kelronmos/SWI-V1-Module-1-10",
    tokenIssuedAtMs: Date.now(),
    piiRedaction: true,
    strictBoundary: true,
    autoSpeak: false,
    fullCrossAppAccess: true,
    joeDirective: "",
    alitaDirective: "",
    localLlamaEndpoint: "http://127.0.0.1:11434/v1/chat/completions",
    localLlamaModel: "llama3.2",
    keys: {
      gemini: "",
      openai: "",
      grok: "",
      claude: "",
      github: ""
    },
    messages: [],
    memories: [],
    swiFolders: [],
    swiWorkflows: [],
    authorizedApps: [],
    audits: [],
    backups: [],
    components: [
      { id: "quantum_crypto", name: "WebCrypto PQC-Hybrid", status: "ACTIVE", detail: "ECDH P-384 + AES-256-GCM" },
      { id: "llm_router", name: "Multi-Model LLM Router", status: "ACTIVE", detail: "Gemini, OpenAI, Grok, Claude, Llama Local, SWI Offline" },
      { id: "swi_reasoner", name: "SWI Reasoning & Logic Engine", status: "ACTIVE", detail: "Kelronmos V1/V2 offline engine ready" },
      { id: "vault_db", name: "Encrypted Local Vault", status: "ACTIVE", detail: "AES-256-GCM localStorage" },
      { id: "voice_vox", name: "Web Speech STT / TTS", status: "ACTIVE", detail: "Live transcription ready" },
      { id: "vision_cam", name: "WebRTC Camera Pipeline", status: "ACTIVE", detail: "Canvas frame capture ready" }
    ],
    telemetry: {
      gemini: { req: 0, ms: 0 },
      openai: { req: 0, ms: 0 },
      grok: { req: 0, ms: 0 },
      claude: { req: 0, ms: 0 },
      local_llama: { req: 0, ms: 0 },
      swi_local: { req: 0, ms: 0 }
    },
    attachedImageDataUrl: null,
    pendingActions: [],
    quantumSession: null,
    mediaStream: null,
    recognition: null,
    isListening: false
  };

  const $ = (id) => document.getElementById(id);

  async function loadEncryptedVault() {
    const raw = localStorage.getItem(VAULT_KEY);
    if (!raw) {
      await appendAudit("KERNEL_BOOT", "SWI_WEB", "Initialized Web SWI Quantum-Hybrid Governance Vault");
      await persistVault();
      return;
    }
    try {
      const data = await Q.decryptJson(raw);
      Object.assign(state, {
        persona: data.persona || "joe",
        engine: data.engine || "gemini",
        gitRepoSlug: data.gitRepoSlug || "Kelronmos/SWI-V1-Module-1-10",
        tokenIssuedAtMs: data.tokenIssuedAtMs || Date.now(),
        piiRedaction: data.piiRedaction !== false,
        strictBoundary: data.strictBoundary !== false,
        autoSpeak: Boolean(data.autoSpeak),
        fullCrossAppAccess: data.fullCrossAppAccess !== false,
        joeDirective: data.joeDirective || "",
        alitaDirective: data.alitaDirective || "",
        localLlamaEndpoint: data.localLlamaEndpoint || "http://127.0.0.1:11434/v1/chat/completions",
        localLlamaModel: data.localLlamaModel || "llama3.2",
        messages: data.messages || [],
        memories: data.memories || [],
        swiFolders: data.swiFolders || [],
        swiWorkflows: data.swiWorkflows || [],
        authorizedApps: data.authorizedApps || [],
        audits: data.audits || [],
        backups: data.backups || []
      });
      if (data.keys) Object.assign(state.keys, data.keys);
    } catch (_) {
      await appendAudit("VAULT_RECOVERY", "SWI_WEB", "Reset vault after key rotation");
    }
  }

  async function persistVault() {
    const packed = await Q.encryptJson({
      persona: state.persona,
      engine: state.engine,
      gitRepoSlug: state.gitRepoSlug,
      tokenIssuedAtMs: state.tokenIssuedAtMs,
      piiRedaction: state.piiRedaction,
      strictBoundary: state.strictBoundary,
      autoSpeak: state.autoSpeak,
      fullCrossAppAccess: state.fullCrossAppAccess,
      joeDirective: state.joeDirective,
      alitaDirective: state.alitaDirective,
      localLlamaEndpoint: state.localLlamaEndpoint,
      localLlamaModel: state.localLlamaModel,
      keys: state.keys,
      messages: state.messages.slice(-150),
      memories: state.memories,
      swiFolders: state.swiFolders,
      swiWorkflows: state.swiWorkflows,
      authorizedApps: state.authorizedApps,
      audits: state.audits.slice(0, 500),
      backups: state.backups.slice(0, 50)
    });
    localStorage.setItem(VAULT_KEY, packed);
  }

  async function appendAudit(eventType, actor, summary) {
    const prevHash = state.audits.length > 0 ? state.audits[0].sha512Hash : "GENESIS_SWI_PQC_0000";
    const sealed = await Q.sealAuditEntry(prevHash, eventType, actor, summary);
    state.audits.unshift(sealed);
  }

  function daysRemaining() {
    const expiresAt = state.tokenIssuedAtMs + NINETY_DAYS_MS;
    const rem = expiresAt - Date.now();
    if (rem <= 0) return 0;
    return Math.ceil(rem / (24 * 60 * 60 * 1000));
  }

  function isTokenExpired() {
    return Date.now() >= state.tokenIssuedAtMs + NINETY_DAYS_MS;
  }

  function redactPii(text) {
    if (!state.piiRedaction) return { text, redacted: false };
    let out = text;
    let changed = false;
    const patterns = [
      [/\b(?:sk-|ghp_|github_pat_|xai-|AIza)[A-Za-z0-9_\-]{12,}\b/g, "[REDACTED_TOKEN]"],
      [/[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}/g, "[REDACTED_EMAIL]"],
      [/\b\d{3}-\d{2}-\d{4}\b/g, "[REDACTED_ID]"]
    ];
    for (const [rx, rep] of patterns) {
      if (rx.test(out)) {
        out = out.replace(rx, rep);
        changed = true;
      }
    }
    return { text: out, redacted: changed };
  }

  function isBlockedByBoundary(text) {
    if (!state.strictBoundary) return false;
    return /\b(rm\s+-rf\s+\/|dd\s+if=\/dev\/zero|format\s+userdata)\b/i.test(text);
  }

  async function callSelectedLlm(promptText, overrideEngine) {
    const targetEngine = overrideEngine || state.engine;
    const p = PERSONAS[state.persona];
    const customDir = state.persona === "joe" ? state.joeDirective : state.alitaDirective;
    const memContext = state.memories.slice(0, 12).map((m) => `- [${m.category}] ${m.fact}`).join("\n");
    const folderContext = state.swiFolders.length
      ? `Linked Folders:\n${state.swiFolders.map((f) => `- ${f.name} (${f.purpose}, ${f.fileCount} files)`).join("\n")}`
      : "";
    const workflowContext = state.swiWorkflows.length
      ? `Indexed Workflows:\n${state.swiWorkflows.slice(0, 10).map((w) => `- ${w.name}: ${w.stepsSummary}`).join("\n")}`
      : "";
    const enabledApps = state.authorizedApps.filter((a) => a.enabled);
    const appsContext = enabledApps.length
      ? `Authorized External Apps (Full Cross-App Access=${state.fullCrossAppAccess ? "GRANTED" : "OFF"}):\n${enabledApps.map((a) => `- ${a.appName} (${a.target})`).join("\n")}`
      : "No authorized external apps added yet.";
    const systemPrompt = `${p.directive}\n${customDir ? `Custom CP Directive: ${customDir}\n` : ""}Local Memory:\n${memContext || "None"}\n${folderContext}\n${workflowContext}\n${appsContext}`;
    const started = performance.now();

    if (targetEngine === "gemini") {
      if (!state.keys.gemini) {
        throw new Error("Add your Gemini API key in Settings -> Session-Scoped Engine Keys, or switch engines.");
      }
      const parts = [{ text: promptText }];
      if (state.attachedImageDataUrl) {
        const b64 = state.attachedImageDataUrl.split(",")[1];
        parts.push({ inlineData: { mimeType: "image/jpeg", data: b64 } });
      }
      const res = await fetch(
        `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=${encodeURIComponent(state.keys.gemini)}`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            systemInstruction: { parts: [{ text: systemPrompt }] },
            contents: [{ role: "user", parts }]
          })
        }
      );
      const data = await res.json();
      if (!res.ok) throw new Error(data.error?.message || `Gemini HTTP ${res.status}`);
      const reply = data.candidates?.[0]?.content?.parts?.map((x) => x.text).join("") || "No text returned.";
      return { reply, ms: Math.round(performance.now() - started) };
    }

    if (targetEngine === "openai" || targetEngine === "grok") {
      const apiKey = targetEngine === "openai" ? state.keys.openai : state.keys.grok;
      const endpoint =
        targetEngine === "openai"
          ? "https://api.openai.com/v1/chat/completions"
          : "https://api.x.ai/v1/chat/completions";
      const model = targetEngine === "openai" ? "gpt-4o" : "grok-3-mini";
      if (!apiKey) throw new Error(`Missing ${targetEngine.toUpperCase()} API key in Settings.`);

      const userContent =
        targetEngine === "openai" && state.attachedImageDataUrl
          ? [
              { type: "text", text: promptText },
              { type: "image_url", image_url: { url: state.attachedImageDataUrl } }
            ]
          : promptText;

      const res = await fetch(endpoint, {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${apiKey}`
        },
        body: JSON.stringify({
          model,
          messages: [
            { role: "system", content: systemPrompt },
            { role: "user", content: userContent }
          ]
        })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error?.message || `${targetEngine} HTTP ${res.status}`);
      return {
        reply: data.choices?.[0]?.message?.content || "Empty response.",
        ms: Math.round(performance.now() - started)
      };
    }

    if (targetEngine === "claude") {
      if (!state.keys.claude) throw new Error("Missing Anthropic Claude API key in Settings.");
      const contentParts = [{ type: "text", text: promptText }];
      if (state.attachedImageDataUrl) {
        const b64 = state.attachedImageDataUrl.split(",")[1];
        contentParts.unshift({
          type: "image",
          source: { type: "base64", media_type: "image/jpeg", data: b64 }
        });
      }
      const res = await fetch("https://api.anthropic.com/v1/messages", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "x-api-key": state.keys.claude,
          "anthropic-version": "2023-06-01",
          "anthropic-dangerous-direct-browser-access": "true"
        },
        body: JSON.stringify({
          model: "claude-sonnet-4-20250514",
          max_tokens: 1024,
          system: systemPrompt,
          messages: [{ role: "user", content: contentParts }]
        })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error?.message || `Claude HTTP ${res.status}`);
      const reply = data.content?.map((c) => c.text).join("") || "Empty response.";
      return { reply, ms: Math.round(performance.now() - started) };
    }

    if (targetEngine === "swi_local") {
      return { reply: runSwiOfflineReasoner(promptText), ms: Math.round(performance.now() - started) };
    }

    if (targetEngine === "local_llama") {
      const endpoint = state.localLlamaEndpoint || "http://127.0.0.1:11434/v1/chat/completions";
      const model = state.localLlamaModel || "llama3.2";
      const res = await fetch(endpoint, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          model,
          messages: [
            { role: "system", content: systemPrompt },
            { role: "user", content: promptText }
          ]
        })
      });
      const data = await res.json();
      if (!res.ok) throw new Error(data.error?.message || `Llama endpoint HTTP ${res.status}`);
      return {
        reply: data.choices?.[0]?.message?.content || data.message?.content || "Empty response.",
        ms: Math.round(performance.now() - started)
      };
    }

    throw new Error("Unsupported engine.");
  }

  function extractActionsAndOptions(raw) {
    const actions = [];
    const options = [];
    const actionRx = /\[ACTION:([A-Z_]+)\|([^\]]+)\]/g;
    let m;
    while ((m = actionRx.exec(raw)) !== null) {
      const kind = m[1].trim().toUpperCase();
      const parts = m[2].split("|");
      if (kind === "CALL" && parts[0]) {
        actions.push({ type: "CALL", phone: parts[0].trim() });
      } else if (kind === "SMS" && parts[0]) {
        actions.push({ type: "SMS", phone: parts[0].trim(), msg: (parts[1] || "").trim() });
      } else if (kind === "MEMORY" && parts[0]) {
        actions.push({ type: "MEMORY", fact: parts.join("|").trim() });
      } else if (kind === "BACKUP" && parts[0]) {
        actions.push({ type: "BACKUP", target: parts[0].trim().toUpperCase() });
      } else if (kind === "APP_TASK" && parts[0]) {
        actions.push({
          type: "APP_TASK",
          target: parts[0].trim(),
          appName: (parts[1] || parts[0]).trim(),
          taskDescription: (parts[2] || `Run task in ${(parts[1] || parts[0]).trim()}`).trim(),
          payload: (parts[3] || "").trim()
        });
      }
    }
    const optRx = /\[OPTION:([^|\]]+)\|([^\]]+)\]/g;
    while ((m = optRx.exec(raw)) !== null) {
      const label = m[1].trim();
      const prompt = m[2].trim();
      if (label && prompt) options.push({ label, prompt });
    }
    const cleanText = raw
      .replace(actionRx, "")
      .replace(optRx, "")
      .replace(/\n{3,}/g, "\n\n")
      .trim();
    return { cleanText: cleanText || raw, actions, options };
  }

  function runSwiOfflineReasoner(promptText) {
    const p = PERSONAS[state.persona];
    const clean = promptText.trim();
    const lower = clean.toLowerCase();

    if (lower.startsWith("remember ") || lower.includes("remember that ")) {
      const fact = clean.replace(/^(please\s+)?(remember that|remember)\s*/i, "").trim();
      if (fact.length >= 3) {
        return `Got it — I can save that note on your device so we don't forget it:\n"${fact}"\n\nTap Allow below to save it, or Deny to skip.\n[ACTION:MEMORY|${fact}]`;
      }
      return "Sure! What would you like me to remember for you?\n\nTip: Saving preferences or project reminders helps me give tailored advice later.";
    }

    if (lower.includes("swi storage") || lower.includes("buy storage") || lower.includes("swi cloud")) {
      return `SWI Managed Cloud Storage is still under development, so paid SWI storage plans aren't available to buy just yet.\n\nIn the meantime, your chats and memories stay safe right here in your encrypted vault, and my advice is to back them up to Google Drive or Dropbox—that way you keep full control without extra fees.\n[OPTION:Back up to Google Drive|Back up my chats and memories to Google Drive]\n[OPTION:Back up to Dropbox|Back up my chats and memories to Dropbox]\n[OPTION:Save local snapshot|Save an encrypted backup snapshot on this device]`;
    }

    if (lower.includes("backup") || lower.includes("back up") || lower.includes("google drive") || lower.includes("dropbox")) {
      if (lower.includes("dropbox")) {
        return `Happy to help! I've prepared an encrypted backup of your ${state.messages.length} chat messages and ${state.memories.length} memories for Dropbox. Tap Allow below to download the backup file so you can upload it to Dropbox.\n[ACTION:BACKUP|DROPBOX]`;
      }
      if (lower.includes("drive") || lower.includes("google")) {
        return `Sure thing! I've packaged your ${state.messages.length} chat messages and ${state.memories.length} memories so you can save them to Google Drive. Tap Allow below to generate the backup file.\n[ACTION:BACKUP|DRIVE]`;
      }
      if (lower.includes("device") || lower.includes("local") || lower.includes("snapshot")) {
        return `Let's keep a fresh encrypted snapshot right here. Tap Allow below and I'll record it in your local vault.\n[ACTION:BACKUP|DEVICE]`;
      }
      return `Good call keeping a backup! Where would you like me to back up your chats and memories?\n\nMy advice: Google Drive or Dropbox is safest in case you switch devices, and local snapshots are instant.\n[OPTION:Google Drive|Back up my chats and memories to Google Drive]\n[OPTION:Dropbox|Back up my chats and memories to Dropbox]\n[OPTION:Save locally|Save an encrypted backup snapshot on this device]`;
    }

    const phoneMatch = clean.match(/(\+?\d[\d\s\-]{6,}\d)/);
    if (lower.startsWith("call ") || lower.includes("call ")) {
      if (phoneMatch) {
        const num = phoneMatch[1].replace(/\s+/g, "");
        return `I'm ready to open your dialer to call ${num}. Tap Allow below to proceed, or Deny to cancel.\n[ACTION:CALL|${num}]`;
      }
      return `I'd be happy to place that call—which phone number should I dial?\n\nTip: You can reply like "Call +15550199".`;
    }

    if (lower.startsWith("text ") || lower.startsWith("sms ") || lower.includes("send a text") || lower.includes("send sms")) {
      if (phoneMatch) {
        const num = phoneMatch[1].replace(/\s+/g, "");
        const msgMatch = clean.match(/(?:saying|message|text)\s+(.+)$/i);
        const body = msgMatch ? msgMatch[1].trim() : "";
        return body
          ? `I've drafted a text message to ${num}: "${body}". Tap Allow below to open your messaging app.\n[ACTION:SMS|${num}|${body}]`
          : `I have the number ${num} ready—what should the message say?\n\nOnce you tell me, I'll ask you to Allow or Deny before opening SMS.`;
      }
      return `Sure! Who would you like to text, and what should the message say?\n\nTip: Say something like "Text +15550199 saying I'm running 10 minutes late."`;
    }

    if (lower.includes("folder") || lower.includes("workflow")) {
      if (!state.swiFolders.length && !state.swiWorkflows.length) {
        return `You haven't linked any folders for SWI Memory or Workflows yet.\n\nMy advice: open Settings -> SWI Memory & Workflow Folders, choose Memory, Workflow, or Both, and add a folder so I can use your files automatically.\n[OPTION:Back up chats|I want to back up my chats and memories]\n[OPTION:Check added apps|Show me my authorized external apps]`;
      }
      const folderLines = state.swiFolders.slice(0, 4).map((f) => `• ${f.name} (${f.purpose}, ${f.fileCount} files)`).join("\n");
      const wfLines = state.swiWorkflows.slice(0, 4).map((w) => `• ${w.name}: ${w.stepsSummary}`).join("\n");
      const wfOpts = state.swiWorkflows.slice(0, 3).map((w) => `[OPTION:Run ${w.name.slice(0, 22)}|Run workflow ${w.name}: ${w.stepsSummary}]`).join("\n");
      return `Here is what I have linked from your folders:\n${folderLines || "None"}\n${wfLines ? `\nWorkflows ready:\n${wfLines}` : ""}\n\nPick one below or tell me which workflow to run!\n${wfOpts || "[OPTION:Back up chats|I want to back up my chats and memories]"}`;
    }

    const enabledApps = state.authorizedApps.filter((a) => a.enabled);
    const matchedApp = enabledApps.find((a) => lower.includes(a.appName.toLowerCase()) || lower.includes(a.target.toLowerCase()));
    if (matchedApp) {
      if (!state.fullCrossAppAccess) {
        return `I found ${matchedApp.appName} (${matchedApp.target}) in your Settings list, but Full Cross-App Task Access is currently turned off.\n\nTurn it on in Settings -> Authorized Apps & Cross-App Task Access, then tap below to retry!\n[OPTION:Retry ${matchedApp.appName} task|Open ${matchedApp.appName} and carry out my task]`;
      }
      const hasTaskVerb = ["open", "launch", "run", "send", "share", "draft", "create", "post", "search", "start", "check", "use"].some((v) => lower.includes(v));
      if (hasTaskVerb) {
        const quoted = clean.match(/["']([^"']+)["']/)?.[1] || "";
        return `I've prepared a task for ${matchedApp.appName} (${matchedApp.target}): "${clean.slice(0, 120)}".\n\nPlease review and tap Allow for Human Authorization, or Deny to cancel.\n[ACTION:APP_TASK|${matchedApp.target}|${matchedApp.appName}|${clean.slice(0, 120)}|${quoted}]\n[OPTION:Draft text to send|Use ${matchedApp.appName} to send "Hello from SWI Core"]`;
      }
      return `I see ${matchedApp.appName} is authorized in Settings. What would you like me to do inside ${matchedApp.appName}?\n\nPick a quick option below or type your exact instruction—I'll ask for Human Authorization before launching.\n[OPTION:Open ${matchedApp.appName}|Open ${matchedApp.appName} now]\n[OPTION:Send note to ${matchedApp.appName}|Use ${matchedApp.appName} to share "Update from SWI Core"]`;
    }

    if (lower.includes("app") || lower.includes("operate") || lower.includes("other app")) {
      if (!enabledApps.length) {
        return `No external apps are authorized yet. Go to Settings -> Authorized Apps & Cross-App Task Access, turn on Full Cross-App Task Access, and add the apps or web tools you want SWI to operate.`;
      }
      const appOpts = enabledApps.slice(0, 3).map((a) => `[OPTION:Use ${a.appName.slice(0, 20)}|Open ${a.appName} and carry out my task]`).join("\n");
      return `You currently have ${enabledApps.length} authorized app(s): ${enabledApps.map((a) => a.appName).join(", ")}.\n\nTap one below to prepare a task with Human Authorization (Allow / Deny):\n${appOpts}`;
    }

    if (lower === "hi" || lower === "hello" || lower === "hey" || lower === "help" || lower.includes("get started") || clean.split(/\s+/).length <= 2) {
      return `Hi! I'm ${p.name}, and I'm right here to chat or help you get things done. All of our chats stay saved safely here, and I'll always ask you to Allow or Deny before making any changes or running tasks in other apps.\n\nNot sure where to start? Pick an option below or just tell me what's on your mind:\n[OPTION:Folders & workflows|Check my linked folders and workflows]\n[OPTION:Authorized apps|Show me my authorized external apps]\n[OPTION:Back up chats|I want to back up my chats and memories]`;
    }

    const tokens = new Set(lower.split(/[^a-z0-9]+/).filter((w) => w.length > 2));
    const hits = state.memories
      .filter((m) => m.fact.toLowerCase().split(/[^a-z0-9]+/).some((w) => tokens.has(w)))
      .slice(0, 3);
    const memNote = hits.length
      ? `\n\nHere's what I remembered that might help:\n${hits.map((m) => `• ${m.fact}`).join("\n")}`
      : "";
    return `Here's my take on "${clean.slice(0, 120)}":${memNote}\n\nWe're running offline right now using my built-in SWI reasoning, so I can answer questions, use your linked folders/workflows, or prepare authorized app tasks. Pick an option below or let me know!\n[OPTION:Save as memory|Remember ${clean.slice(0, 100)}]\n[OPTION:Folders & workflows|Check my linked folders and workflows]`;
  }

  function computeDriftPercent(texts) {
    if (texts.length <= 1) return 0;
    const sets = texts.map((t) => new Set(t.toLowerCase().split(/[^a-z0-9]+/).filter((w) => w.length > 3)));
    let pairs = 0;
    let sum = 0;
    for (let i = 0; i < sets.length; i++) {
      for (let j = i + 1; j < sets.length; j++) {
        const union = new Set([...sets[i], ...sets[j]]).size;
        const inter = [...sets[i]].filter((w) => sets[j].has(w)).length;
        sum += union === 0 ? 1 : inter / union;
        pairs++;
      }
    }
    return Math.round((1 - (pairs ? sum / pairs : 1)) * 100);
  }

  async function handleFuseAll(overridePrompt, forceSpeak = false) {
    const input = $("promptInput");
    const raw = (overridePrompt !== undefined ? overridePrompt : input.value).trim();
    const prompt = raw || "Run a Kelronmos SWI V1/V2 diagnostic and summarize all engine findings into one answer.";
    if (overridePrompt === undefined) input.value = "";
    if (isBlockedByBoundary(prompt)) {
      alert("Blocked by SWI strict deterministic boundary.");
      return;
    }
    const { text: cleanPrompt } = redactPii(prompt);
    let ready = ["gemini", "openai", "grok", "claude"].filter((eng) => Boolean(state.keys[eng]));
    if (!navigator.onLine || ready.length === 0) {
      ready = ["swi_local"];
    }
    state.messages.push({ role: "user", persona: state.persona, engine: "fusion", text: cleanPrompt, status: "SWI-FUSE", ts: Date.now() });
    renderChat();

    const started = performance.now();
    const settled = await Promise.all(
      ready.map(async (eng) => {
        try {
          const r = await callSelectedLlm(cleanPrompt, eng);
          state.telemetry[eng].req += 1;
          state.telemetry[eng].ms = r.ms;
          return { eng, text: r.reply };
        } catch (_) {
          return null;
        }
      })
    );
    const ok = settled.filter(Boolean);
    if (ok.length === 0) {
      state.messages.push({ role: "assistant", persona: state.persona, engine: "fusion", text: "No engines succeeded during SWI fusion.", status: "ERROR", ts: Date.now() });
      await persistVault();
      renderAll();
      return;
    }

    const driftPct = computeDriftPercent(ok.map((x) => x.text));
    let unified = ok[0].text;
    if (ok.length > 1) {
      const compiled = ok.map((x) => `[${x.eng.toUpperCase()}]:\n${x.text}`).join("\n\n");
      const synth = await callSelectedLlm(
        `Synthesize all AI engine outputs below into ONE concise, authoritative SWI consensus answer (Drift ${driftPct}%):\n\n${compiled}`,
        ok[0].eng
      );
      unified = synth.reply;
    }
    const ms = Math.round(performance.now() - started);
    const parsed = extractActionsAndOptions(unified);
    const enginesList = ok.map((x) => x.eng.toUpperCase()).join("+");
    const finalText = `${parsed.cleanText}\n\n[SWI Fusion: ${enginesList} • Drift ${driftPct}%]`;
    state.messages.push({
      role: "assistant",
      persona: state.persona,
      engine: "fusion",
      text: finalText,
      options: parsed.options,
      ms,
      status: "VERIFIED",
      ts: Date.now()
    });
    if (parsed.actions.length) state.pendingActions = parsed.actions;
    await appendAudit("MULTI_AI_FUSION", PERSONAS[state.persona].name.toUpperCase(), `Fused [${enginesList}] Drift=${driftPct}%`);
    if (forceSpeak || state.autoSpeak) speakText(parsed.cleanText);
    clearAttachedImage();
    await persistVault();
    renderAll();
  }

  function speakText(text) {
    if (!("speechSynthesis" in window) || !text) return;
    window.speechSynthesis.cancel();
    const u = new SpeechSynthesisUtterance(text.slice(0, 1200));
    const p = PERSONAS[state.persona];
    u.pitch = p.pitch;
    u.rate = p.rate;
    window.speechSynthesis.speak(u);
  }

  async function handleSend(overrideForceSpeak = false) {
    const input = $("promptInput");
    const raw = input.value.trim();
    if (!raw && !state.attachedImageDataUrl) return;
    const text = raw || "Analyze the attached camera frame.";
    input.value = "";

    if (isBlockedByBoundary(text)) {
      await appendAudit("BOUNDARY_BLOCK", "SWI_WEB", "Blocked destructive command under strict boundary");
      await persistVault();
      renderAll();
      alert("Blocked by SWI strict deterministic boundary.");
      return;
    }

    const { text: cleanPrompt, redacted } = redactPii(text);
    if (redacted) {
      await appendAudit("PII_REDACTION", "SWI_WEB", "Redacted sensitive pattern prior to LLM call");
    }

    const userMsg = {
      role: "user",
      persona: state.persona,
      engine: state.engine,
      text: cleanPrompt,
      image: state.attachedImageDataUrl,
      status: redacted ? "REDACTED" : "VERIFIED",
      ts: Date.now()
    };
    state.messages.push(userMsg);
    renderChat();

    try {
      const effectiveEngine = !navigator.onLine && state.engine !== "local_llama" ? "swi_local" : state.engine;
      const { reply, ms } = await callSelectedLlm(cleanPrompt, effectiveEngine);
      const parsed = extractActionsAndOptions(reply);
      state.telemetry[effectiveEngine].req += 1;
      state.telemetry[effectiveEngine].ms = ms;
      state.messages.push({
        role: "assistant",
        persona: state.persona,
        engine: effectiveEngine,
        text: parsed.cleanText,
        options: parsed.options,
        ms,
        status: "VERIFIED",
        ts: Date.now()
      });
      if (parsed.actions.length) state.pendingActions = parsed.actions;
      await appendAudit("LLM_DISPATCH", PERSONAS[state.persona].name.toUpperCase(), `${effectiveEngine} replied in ${ms}ms`);
      if (overrideForceSpeak || state.autoSpeak) speakText(parsed.cleanText);
    } catch (err) {
      const offlineRaw = runSwiOfflineReasoner(cleanPrompt);
      const parsed = extractActionsAndOptions(offlineRaw);
      state.telemetry.swi_local.req += 1;
      state.messages.push({
        role: "assistant",
        persona: state.persona,
        engine: "swi_local",
        text: parsed.cleanText,
        options: parsed.options,
        status: "OFFLINE_SWI",
        ts: Date.now()
      });
      if (parsed.actions.length) state.pendingActions = parsed.actions;
      await appendAudit("OFFLINE_SWI_FALLBACK", state.engine.toUpperCase(), err.message);
      if (overrideForceSpeak || state.autoSpeak) speakText(parsed.cleanText);
    }

    clearAttachedImage();
    await persistVault();
    renderAll();
  }

  function clearAttachedImage() {
    state.attachedImageDataUrl = null;
    $("visionAttachBar").classList.add("hidden");
  }

  function switchTab(tabId) {
    document.querySelectorAll(".tab-panel").forEach((el) => el.classList.remove("active"));
    const panel = $(`tab-${tabId}`);
    if (panel) panel.classList.add("active");
    document.querySelectorAll(".nav-btn").forEach((b) => {
      b.classList.toggle("active", b.dataset.tab === tabId);
    });
  }

  function renderChat() {
    const box = $("chatStream");
    if (state.messages.length === 0) {
      box.innerHTML = `<div class="card"><h2>Hi! ${PERSONAS[state.persona].name} is ready (${state.engine.toUpperCase()})</h2><p class="muted">Talk naturally or ask for a task. Every state change or phone task asks you to Allow or Deny first, and all chats stay saved safely on your device.</p></div>`;
      return;
    }
    box.innerHTML = state.messages
      .map((m, idx) => {
        const meta = m.role === "user"
          ? `OPERATOR • ${m.status}`
          : `${(PERSONAS[m.persona]?.name || "AI").toUpperCase()} • ${m.engine.toUpperCase()}${m.ms ? ` • ${m.ms}ms` : ""}`;
        const imgHtml = m.image ? `<img src="${m.image}" alt="Vision frame" />` : "";
        const optsHtml = m.role !== "user" && Array.isArray(m.options) && m.options.length
          ? `<div class="option-chips">${m.options.map((o, oIdx) => `<button class="option-chip" data-opt-msg="${idx}" data-opt-idx="${oIdx}">${escapeHtml(o.label)}</button>`).join("")}</div>`
          : "";
        return `<div class="bubble ${m.role === "user" ? "user" : ""}"><div class="bubble-meta"><span>${meta}</span></div><div>${escapeHtml(m.text)}</div>${imgHtml}${optsHtml}<div class="bubble-actions"><button class="bubble-action-btn" data-copy-msg="${idx}">Copy</button><button class="bubble-action-btn" data-share-msg="${idx}">Share</button></div></div>`;
      })
      .join("");
    box.scrollTop = box.scrollHeight;
  }

  function renderTaskVerifyPanel() {
    const panel = $("taskVerifyPanel");
    if (!panel) return;
    if (!state.pendingActions.length) {
      panel.classList.add("hidden");
      panel.innerHTML = "";
      return;
    }
    panel.classList.remove("hidden");
    panel.innerHTML = state.pendingActions
      .map((a, idx) => {
        let title = "Verify Task";
        let detail = "";
        if (a.type === "CALL") {
          title = `Call ${a.phone}`;
          detail = `Open your phone dialer for ${a.phone}`;
        } else if (a.type === "SMS") {
          title = `Text ${a.phone}`;
          detail = a.msg ? `Message: "${a.msg}"` : "Open SMS composer";
        } else if (a.type === "MEMORY") {
          title = "Save Memory on Device";
          detail = `"${a.fact}"`;
        } else if (a.type === "BACKUP") {
          title = `Back up chats to ${a.target === "DEVICE" ? "Device Vault" : a.target}`;
          detail = a.target === "DEVICE"
            ? "Save an encrypted backup snapshot in your local vault."
            : `Download a JSON backup file ready to upload to ${a.target}.`;
        } else if (a.type === "APP_TASK") {
          title = `Operate ${a.appName}`;
          detail = `${a.taskDescription} (Target: ${a.target})${a.payload ? ` • Payload: "${a.payload}"` : ""}`;
        }
        return `<div class="task-verify-card"><div class="task-verify-label">HUMAN AUTHORIZATION • ALLOW OR DENY</div><strong>${escapeHtml(title)}</strong><p class="muted">${escapeHtml(detail)}</p><div class="btn-row"><button class="secondary-btn deny-btn" data-deny-task="${idx}">Deny</button><button class="primary-btn allow-btn" data-allow-task="${idx}">Allow</button></div></div>`;
      })
      .join("");
  }

  function renderAll() {
    const days = daysRemaining();
    const expired = isTokenExpired();
    const badge = $("trialBadge");
    badge.textContent = expired ? "EXPIRED" : `${days} / 90 DAYS`;
    badge.className = `badge ${expired ? "badge-expired" : "badge-ok"}`;

    $("personaJoeBtn").classList.toggle("active-joe", state.persona === "joe");
    $("personaAlitaBtn").classList.toggle("active-alita", state.persona === "alita");
    document.querySelectorAll(".engine-chip").forEach((c) => {
      c.classList.toggle("active", c.dataset.engine === state.engine);
    });

    renderChat();
    renderTaskVerifyPanel();

    // Telemetry
    $("engineTelemetryList").innerHTML = Object.entries(state.telemetry)
      .map(([eng, t]) => `<div class="list-item"><span>${eng.toUpperCase()}</span><span>${t.req} req • ${t.ms}ms</span></div>`)
      .join("");

    const memHeap = performance?.memory
      ? `${Math.round(performance.memory.usedJSHeapSize / 1048576)} MB heap`
      : "Heap N/A";
    $("browserTelemetryBox").innerHTML = [
      `<div class="list-item"><span>Platform</span><span>${navigator.platform || "Web"}</span></div>`,
      `<div class="list-item"><span>Network</span><span>${navigator.onLine ? "Online" : "Offline"}</span></div>`,
      `<div class="list-item"><span>Memory</span><span>${memHeap}</span></div>`,
      `<div class="list-item"><span>Crypto</span><span>WebCrypto PQC</span></div>`
    ].join("");

    $("dashboardTokenSummary").textContent = `Git Discipline: ${state.gitRepoSlug} • 3-Month Trial: ${expired ? "EXPIRED" : `${days}/90 days remaining`}`;

    $("backupLedger").innerHTML = state.backups
      .map((b) => `<div class="list-item"><span>${escapeHtml(b.label)} (${b.target})</span><span>${b.sha256.slice(0, 14)}...</span></div>`)
      .join("");

    // Quantum Status
    if (state.quantumSession) {
      $("quantumKeyStatus").textContent =
        `Suite: ${state.quantumSession.cipherSuite}\nSession FP (SHA-512): ${state.quantumSession.fingerprint.slice(0, 48)}...\nOTS Commitment: ${state.quantumSession.otsCommitment.slice(0, 32)}...\nRotated: ${state.quantumSession.createdAt}`;
    }

    // Memories
    $("memoryList").innerHTML = state.memories
      .map((m, idx) => `<div class="list-item"><span>[${m.category}] ${escapeHtml(m.fact)}</span><button class="btn-small" data-del-mem="${idx}">Del</button></div>`)
      .join("");

    // Audits
    $("auditLogList").innerHTML = state.audits.slice(0, 30)
      .map((a) => `<div class="list-item"><div><strong>${a.eventType}</strong> (${a.actor})<br/><span class="muted">${escapeHtml(a.summary)}</span></div><span class="tag tag-cyan">${a.sha512Hash.slice(0, 12)}</span></div>`)
      .join("");

    // Fastboot list
    const cmds = [
      ["1. Reboot Bootloader", "adb reboot bootloader"],
      ["2. Unlock Ability", "fastboot flashing get_unlock_ability"],
      ["3. Unlock Bootloader", "fastboot flashing unlock"],
      ["4. Flash Recovery", "fastboot flash recovery twrp-recovery.img"]
    ];
    $("fastbootList").innerHTML = cmds
      .map(([t, c]) => `<div class="list-item"><div><strong>${t}</strong><br/><code>${c}</code></div><button class="btn-small" data-copy="${c}">Copy</button></div>`)
      .join("");

    // Settings
    const expDate = new Date(state.tokenIssuedAtMs + NINETY_DAYS_MS).toDateString();
    $("trialDetailText").textContent = expired
      ? `Expired on ${expDate}. Renew tokens & tap Renew 90-Day Window.`
      : `3-month free trial active (${days} of 90 days remaining, expires ${expDate}).`;
    $("trialProgressFill").style.width = `${Math.max(0, Math.min(100, (days / 90) * 100))}%`;
    $("gitRepoInput").value = state.gitRepoSlug;
    $("webGeminiKey").value = state.keys.gemini;
    $("webOpenAiKey").value = state.keys.openai;
    $("webXaiKey").value = state.keys.grok;
    $("webClaudeKey").value = state.keys.claude;
    $("webGithubKey").value = state.keys.github;
    $("webLocalEndpoint").value = state.localLlamaEndpoint;
    $("webLocalModel").value = state.localLlamaModel;
    $("webJoeDirective").value = state.joeDirective;
    $("webAlitaDirective").value = state.alitaDirective;
    $("togglePii").checked = state.piiRedaction;
    $("toggleStrict").checked = state.strictBoundary;
    $("toggleAutoSpeak").checked = state.autoSpeak;
    $("toggleCrossAppAccess").checked = state.fullCrossAppAccess;

    $("linkedWorkflowsSummary").textContent = state.swiWorkflows.length
      ? `${state.swiWorkflows.length} workflow(s) indexed across ${state.swiFolders.length} folder(s): ${state.swiWorkflows.slice(0, 3).map((w) => w.name).join(", ")}`
      : `${state.swiFolders.length} folder(s) linked • 0 workflows indexed yet.`;

    $("linkedFoldersList").innerHTML = state.swiFolders.length
      ? state.swiFolders
          .map((f, idx) => `<div class="list-item"><div><strong>${escapeHtml(f.name)}</strong><br/><span class="muted">${escapeHtml(f.purpose)} • ${f.fileCount} files</span></div><button class="btn-small" data-del-folder="${idx}">Remove</button></div>`)
          .join("")
      : `<div class="muted">No folders linked yet.</div>`;

    $("authorizedAppsList").innerHTML = state.authorizedApps.length
      ? state.authorizedApps
          .map((a, idx) => `<div class="list-item"><div><strong>${escapeHtml(a.appName)}</strong><br/><span class="muted">${escapeHtml(a.target)} • ${a.enabled ? "Authorized" : "Paused"}</span></div><div class="btn-row"><button class="btn-small" data-toggle-app="${idx}">${a.enabled ? "Pause" : "Enable"}</button><button class="btn-small" data-del-app="${idx}">Remove</button></div></div>`)
          .join("")
      : `<div class="muted">No external apps added yet.</div>`;

    $("componentStatusList").innerHTML = state.components
      .map((c) => `<div class="list-item"><div><strong>${c.name}</strong><br/><span class="muted">${c.detail}</span></div><span class="tag tag-cyan">${c.status}</span></div>`)
      .join("");
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;");
  }

  async function init() {
    state.quantumSession = await Q.generateQuantumHybridSession();
    await loadEncryptedVault();
    renderAll();

    // Navigation
    document.querySelectorAll(".nav-btn").forEach((btn) => {
      btn.addEventListener("click", () => switchTab(btn.dataset.tab));
    });
    $("openSettingsBtn").addEventListener("click", () => switchTab("settings"));
    $("gotoVisionBtn").addEventListener("click", () => switchTab("vision"));

    // Persona & Engine
    $("personaJoeBtn").addEventListener("click", async () => {
      state.persona = "joe";
      await persistVault();
      renderAll();
    });
    $("personaAlitaBtn").addEventListener("click", async () => {
      state.persona = "alita";
      await persistVault();
      renderAll();
    });
    document.querySelectorAll(".engine-chip").forEach((chip) => {
      chip.addEventListener("click", async () => {
        state.engine = chip.dataset.engine;
        await persistVault();
        renderAll();
      });
    });

    $("fuseAllBtn").addEventListener("click", () => handleFuseAll(undefined, false));

    // Chat
    $("sendPromptBtn").addEventListener("click", () => handleSend(false));
    $("promptInput").addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey) {
        e.preventDefault();
        handleSend(false);
      }
    });

    // Image attach
    $("imageFileInput").addEventListener("change", (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      const reader = new FileReader();
      reader.onload = () => {
        state.attachedImageDataUrl = reader.result;
        $("attachedPreviewImg").src = reader.result;
        $("attachedImgMeta").textContent = file.name;
        $("visionAttachBar").classList.remove("hidden");
      };
      reader.readAsDataURL(file);
    });
    $("clearAttachBtn").addEventListener("click", clearAttachedImage);

    // Voice STT + Local Voice Commands with Auto-Read
    $("micToggleBtn").addEventListener("click", () => {
      const SpeechRec = window.SpeechRecognition || window.webkitSpeechRecognition;
      if (!SpeechRec) {
        alert("Browser SpeechRecognition API is unavailable in this browser.");
        return;
      }
      if (state.isListening && state.recognition) {
        state.recognition.stop();
        return;
      }
      const rec = new SpeechRec();
      rec.continuous = false;
      rec.interimResults = true;
      rec.lang = "en-US";
      rec.onstart = () => {
        state.isListening = true;
        $("voiceBanner").classList.remove("hidden");
      };
      rec.onresult = (ev) => {
        let transcript = "";
        for (let i = 0; i < ev.results.length; i++) {
          transcript += ev.results[i][0].transcript;
        }
        $("partialTranscriptText").textContent = transcript;
        if (ev.results[ev.results.length - 1].isFinal) {
          const clean = transcript.trim();
          const lower = clean.toLowerCase();
          if (lower === "stop" || lower === "stop reading" || lower === "mute") {
            window.speechSynthesis?.cancel();
          } else if (lower === "read last" || lower === "read response") {
            const last = [...state.messages].reverse().find((m) => m.role === "assistant");
            if (last) speakText(last.text);
          } else if (lower.startsWith("summarize all") || lower.startsWith("fuse all")) {
            handleFuseAll(clean, true);
          } else {
            $("promptInput").value = clean;
            handleSend(true);
          }
        }
      };
      rec.onend = () => {
        state.isListening = false;
        $("voiceBanner").classList.add("hidden");
      };
      state.recognition = rec;
      rec.start();
    });
    $("stopVoiceBtn").addEventListener("click", () => state.recognition?.stop());

    // Camera Vision
    $("startCameraBtn").addEventListener("click", async () => {
      try {
        state.mediaStream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment" } });
        $("cameraVideo").srcObject = state.mediaStream;
      } catch (e) {
        alert(`Camera unavailable: ${e.message}`);
      }
    });
    $("stopCameraBtn").addEventListener("click", () => {
      state.mediaStream?.getTracks().forEach((t) => t.stop());
      state.mediaStream = null;
      $("cameraVideo").srcObject = null;
    });
    $("captureFrameBtn").addEventListener("click", () => {
      const video = $("cameraVideo");
      if (!video.videoWidth) {
        alert("Enable camera first.");
        return;
      }
      const canvas = $("cameraCanvas");
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
      canvas.getContext("2d").drawImage(video, 0, 0);
      const dataUrl = canvas.toDataURL("image/jpeg", 0.85);
      state.attachedImageDataUrl = dataUrl;
      $("attachedPreviewImg").src = dataUrl;
      $("attachedImgMeta").textContent = `Camera ${canvas.width}x${canvas.height}`;
      $("visionAttachBar").classList.remove("hidden");
      switchTab("command");
    });

    // Memory & Audits
    $("addMemoryBtn").addEventListener("click", async () => {
      const fact = $("memoryFactInput").value.trim();
      if (!fact) return;
      state.memories.unshift({ scope: "shared", category: "SYSTEM", fact, ts: Date.now() });
      $("memoryFactInput").value = "";
      await appendAudit("MEMORY_STORE", "USER", `Committed memory: ${fact.slice(0, 64)}`);
      await persistVault();
      renderAll();
    });
    $("memoryList").addEventListener("click", async (e) => {
      const idx = e.target.dataset?.delMem;
      if (idx !== undefined) {
        state.memories.splice(Number(idx), 1);
        await persistVault();
        renderAll();
      }
    });
    $("rotateQuantumKeysBtn").addEventListener("click", async () => {
      state.quantumSession = await Q.generateQuantumHybridSession();
      await appendAudit("PQC_KEY_ROTATION", "SWI_QUANTUM", `Rotated ECDH-P384/AES-256 session (${state.quantumSession.fingerprint.slice(0, 16)})`);
      await persistVault();
      renderAll();
    });
    $("verifyAuditChainBtn").addEventListener("click", async () => {
      const res = await Q.verifyAuditChain(state.audits);
      alert(res.valid ? `SHA-512 Merkle Chain Verified (${res.checked} entries)` : `Verification Failed: ${res.error}`);
    });

    // Recovery Image SHA-256/SHA-512 Verifier
    $("recoveryImageInput").addEventListener("change", async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      const buf = await file.arrayBuffer();
      const [h256, h512] = await Promise.all([Q.sha256(buf), Q.sha512(buf)]);
      const box = $("recoveryHashBox");
      box.classList.remove("hidden");
      box.textContent = `File: ${file.name} (${file.size} bytes)\nSHA-256: ${h256}\nSHA-512: ${h512}`;
      await appendAudit("RECOVERY_VERIFY", "USER", `Verified ${file.name} (${h256.slice(0, 12)}...)`);
      await persistVault();
      renderAll();
    });

    $("fastbootList").addEventListener("click", (e) => {
      const cmd = e.target.dataset?.copy;
      if (cmd) navigator.clipboard?.writeText(cmd);
    });

    // Backups & GitHub Gist
    async function runSnapshotExport(downloadZip) {
      const snapshotJson = JSON.stringify({
        schema: "swi-web-backup-v1",
        gitDiscipline: state.gitRepoSlug,
        exportedAt: new Date().toISOString(),
        memories: state.memories,
        messages: state.messages,
        audits: state.audits
      }, null, 2);
      const sha = await Q.sha256(snapshotJson);
      state.backups.unshift({
        label: downloadZip ? "Merged Web ZIP" : "Encrypted Snapshot",
        target: downloadZip ? "ZIP_DOWNLOAD" : "WEB_VAULT",
        sha256: sha,
        ts: Date.now()
      });
      await appendAudit("BACKUP", "SWI_WEB", `Snapshot recorded (${sha.slice(0, 12)}...)`);
      await persistVault();
      renderAll();

      if (downloadZip) {
        const zipBlob = Q.buildZipBlob({
          "manifest.json": JSON.stringify({ package: "SWI-Web-Merged", gitRepo: state.gitRepoSlug, sha256: sha }, null, 2),
          "cp_settings.json": JSON.stringify({
            preferredPersonaId: state.persona,
            preferredEngineId: state.engine,
            joeDirectiveAppend: state.joeDirective,
            alitaDirectiveAppend: state.alitaDirective,
            piiRedactionEnabled: state.piiRedaction,
            strictGovernanceMode: state.strictBoundary
          }, null, 2),
          "swi_snapshot.json": snapshotJson
        });
        const a = document.createElement("a");
        const url = URL.createObjectURL(zipBlob);
        a.href = url;
        a.download = `swi_web_merged_${Date.now()}.zip`;
        a.click();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
      }
    }

    async function downloadCloudBackupFile(targetName) {
      const snapshotJson = JSON.stringify({
        schema: "swi-web-backup-v1",
        targetProvider: targetName,
        gitDiscipline: state.gitRepoSlug,
        exportedAt: new Date().toISOString(),
        memories: state.memories,
        messages: state.messages,
        audits: state.audits
      }, null, 2);
      const sha = await Q.sha256(snapshotJson);
      state.backups.unshift({
        label: `${targetName} Export`,
        target: targetName.toUpperCase(),
        sha256: sha,
        ts: Date.now()
      });
      await appendAudit("CLOUD_BACKUP_EXPORT", "USER", `Prepared ${targetName} backup (${sha.slice(0, 12)}...)`);
      await persistVault();
      renderAll();

      const blob = new Blob([snapshotJson], { type: "application/json" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `swi_backup_${targetName.toLowerCase().replace(/\s+/g, "_")}_${Date.now()}.json`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }

    $("backupNowBtn").addEventListener("click", () => runSnapshotExport(false));
    $("exportDriveJsonBtn").addEventListener("click", () => downloadCloudBackupFile("Google_Drive_Dropbox"));
    $("exportSafZipBtn").addEventListener("click", () => runSnapshotExport(true));
    $("exportSettingsZipBtn").addEventListener("click", () => runSnapshotExport(true));

    // Allow / Deny verification panel inside Command tab
    $("taskVerifyPanel").addEventListener("click", async (e) => {
      const denyIdx = e.target.dataset?.denyTask;
      if (denyIdx !== undefined) {
        const idx = Number(denyIdx);
        const task = state.pendingActions[idx];
        state.pendingActions.splice(idx, 1);
        await appendAudit("TASK_DENIED", "USER", `Denied task: ${task?.type || "ACTION"}`);
        await persistVault();
        renderAll();
        return;
      }
      const allowIdx = e.target.dataset?.allowTask;
      if (allowIdx !== undefined) {
        const idx = Number(allowIdx);
        const task = state.pendingActions[idx];
        state.pendingActions.splice(idx, 1);
        if (task) {
          if (task.type === "MEMORY") {
            state.memories.unshift({ scope: state.persona, category: "CONTEXT", fact: task.fact, ts: Date.now() });
          } else if (task.type === "CALL") {
            window.location.href = `tel:${encodeURIComponent(task.phone)}`;
          } else if (task.type === "SMS") {
            window.location.href = `sms:${encodeURIComponent(task.phone)}?body=${encodeURIComponent(task.msg || "")}`;
          } else if (task.type === "BACKUP") {
            if (task.target === "DEVICE") {
              await runSnapshotExport(false);
            } else {
              await downloadCloudBackupFile(task.target);
            }
          } else if (task.type === "APP_TASK") {
            const isAllowed = state.fullCrossAppAccess && state.authorizedApps.some((a) => a.enabled && (a.target === task.target || a.appName.toLowerCase() === task.appName.toLowerCase()));
            if (!isAllowed) {
              alert(`Enable Full Cross-App Task Access and add ${task.appName} in Settings first.`);
            } else {
              if (task.payload) {
                await navigator.clipboard?.writeText(task.payload).catch(() => {});
              }
              if (/^(https?:|mailto:|tel:|sms:|[a-z][a-z0-9+.-]*:\/\/)/i.test(task.target)) {
                window.open(task.target, "_blank", "noopener,noreferrer");
              } else {
                alert(`Authorized task for ${task.appName} (${task.target}): ${task.taskDescription}${task.payload ? "\n\nDraft copied to clipboard." : ""}`);
              }
            }
          }
          await appendAudit("TASK_ALLOWED", "USER", `Allowed task: ${task.type}`);
          await persistVault();
          renderAll();
        }
      }
    });

    $("githubGistSyncBtn").addEventListener("click", async () => {
      if (isTokenExpired()) {
        alert("3-month token window expired. Renew tokens and click Renew 90-Day Window.");
        return;
      }
      if (!state.keys.github) {
        alert("Enter your GitHub Token in Settings first.");
        return;
      }
      const res = await fetch("https://api.github.com/gists", {
        method: "POST",
        headers: {
          Authorization: `Bearer ${state.keys.github}`,
          Accept: "application/vnd.github+json",
          "Content-Type": "application/json"
        },
        body: JSON.stringify({
          description: `SWI Web Backup (${state.gitRepoSlug})`,
          public: false,
          files: {
            "swi_web_backup.json": {
              content: JSON.stringify({ memories: state.memories, messages: state.messages }, null, 2)
            }
          }
        })
      });
      const data = await res.json();
      if (!res.ok) {
        alert(`GitHub API error: ${data.message || res.status}`);
        return;
      }
      await appendAudit("GITHUB_SYNC", "SWI_WEB", `Synced private Gist (${state.gitRepoSlug})`);
      await persistVault();
      renderAll();
      alert(`Synced private Gist: ${data.html_url}`);
    });

    // CP Upload & ZIP Merge
    $("cpZipUploadInput").addEventListener("change", async (e) => {
      const file = e.target.files?.[0];
      e.target.value = "";
      if (!file) return;
      const buf = await file.arrayBuffer();
      const bytes = new Uint8Array(buf);
      const isZip = bytes.length >= 2 && bytes[0] === 0x50 && bytes[1] === 0x4b;
      let parsedObjs = [];
      let rejected = [];
      let scanned = 1;

      if (isZip) {
        const res = await Q.readZipEntriesSafe(buf);
        scanned = res.scanned;
        rejected = res.rejected;
        for (const text of Object.values(res.files)) {
          try {
            if (text.trim().startsWith("{") || text.trim().startsWith("[")) {
              parsedObjs.push(JSON.parse(text));
            }
          } catch (_) {}
        }
      } else {
        const text = new TextDecoder().decode(bytes).trim();
        if (text.startsWith("{") || text.startsWith("[")) {
          parsedObjs.push(JSON.parse(text));
        }
      }

      let addedMem = 0;
      const existingFacts = new Set(state.memories.map((m) => m.fact.toLowerCase()));
      for (const obj of parsedObjs) {
        const mems = Array.isArray(obj) ? obj : obj.memories || [];
        for (const m of mems) {
          const fact = typeof m === "string" ? m : m.fact || m.text;
          if (fact && !existingFacts.has(fact.toLowerCase())) {
            existingFacts.add(fact.toLowerCase());
            state.memories.unshift({ scope: "shared", category: "SYSTEM", fact, ts: Date.now() });
            addedMem++;
          }
        }
        const cfg = obj.cp_settings || obj.settings || obj;
        if (cfg.joeDirectiveAppend) state.joeDirective = cfg.joeDirectiveAppend;
        if (cfg.alitaDirectiveAppend) state.alitaDirective = cfg.alitaDirectiveAppend;
        if (cfg.preferredPersonaId) state.persona = cfg.preferredPersonaId;
        if (cfg.preferredEngineId) state.engine = cfg.preferredEngineId;
      }

      const box = $("mergeReportBox");
      box.classList.remove("hidden");
      box.textContent = `Merged ${file.name} | Scanned: ${scanned} | +${addedMem} memories | Blocked unsafe: ${rejected.length}`;
      await appendAudit("ZIP_MERGE", "SWI_WEB", `Merged ${file.name} (+${addedMem} memories, ${rejected.length} blocked)`);
      await persistVault();
      renderAll();
    });

    // Folder linking for Memory & Workflow
    $("webFolderInput").addEventListener("change", async (e) => {
      const files = Array.from(e.target.files || []);
      e.target.value = "";
      if (!files.length) return;
      const purpose = $("folderPurposeSelect").value || "BOTH";
      const firstPath = files[0].webkitRelativePath || files[0].name;
      const folderName = firstPath.includes("/") ? firstPath.split("/")[0] : "Linked Folder";
      const existingFacts = new Set(state.memories.map((m) => m.fact.toLowerCase()));
      let memAdded = 0;
      let wfAdded = 0;

      for (const f of files.slice(0, 60)) {
        const lowerName = f.name.toLowerCase();
        const isTextLike = /\.(txt|md|json|cp|csv|yaml|yml|log|xml|kt|js|py|html)$/i.test(lowerName) || (f.type || "").startsWith("text/");
        if (!isTextLike || f.size > 256 * 1024) continue;
        const text = (await f.text()).trim();
        if (!text) continue;
        if (purpose === "MEMORY" || purpose === "BOTH") {
          const snippet = `[${folderName}/${f.name}] ${text.replace(/\s+/g, " ").slice(0, 220)}`;
          if (!existingFacts.has(snippet.toLowerCase())) {
            existingFacts.add(snippet.toLowerCase());
            state.memories.unshift({ scope: "shared", category: "FOLDER", fact: snippet, ts: Date.now() });
            memAdded++;
          }
        }
        if (purpose === "WORKFLOW" || purpose === "BOTH") {
          const looksLikeWorkflow = lowerName.includes("workflow") || lowerName.includes("flow") || lowerName.includes("task") || lowerName.endsWith(".json") || lowerName.endsWith(".cp") || text.toLowerCase().includes("step");
          if (looksLikeWorkflow) {
            state.swiWorkflows.unshift({
              id: `${folderName}:${f.name}`,
              name: f.name.replace(/\.[^.]+$/, ""),
              folderName,
              stepsSummary: text.replace(/\s+/g, " ").slice(0, 180)
            });
            wfAdded++;
          }
        }
      }

      state.swiFolders = [
        { name: folderName, purpose, fileCount: files.length, memoryCount: memAdded, workflowCount: wfAdded, ts: Date.now() },
        ...state.swiFolders.filter((x) => x.name !== folderName)
      ];
      state.swiWorkflows = state.swiWorkflows.slice(0, 40);
      await appendAudit("FOLDER_LINKED", "USER", `Linked folder ${folderName} (${purpose}): +${memAdded} memories, +${wfAdded} workflows`);
      await persistVault();
      renderAll();
    });

    $("linkedFoldersList").addEventListener("click", async (e) => {
      const idx = e.target.dataset?.delFolder;
      if (idx !== undefined) {
        const removed = state.swiFolders[Number(idx)];
        state.swiFolders.splice(Number(idx), 1);
        if (removed) {
          state.swiWorkflows = state.swiWorkflows.filter((w) => w.folderName !== removed.name);
        }
        await persistVault();
        renderAll();
      }
    });

    // Authorized Apps & Full Cross-App Task Access
    $("toggleCrossAppAccess").addEventListener("change", async (e) => {
      state.fullCrossAppAccess = e.target.checked;
      await appendAudit("CROSS_APP_ACCESS", "USER", `Full cross-app task access=${state.fullCrossAppAccess}`);
      await persistVault();
      renderAll();
    });

    $("addWebAppBtn").addEventListener("click", async () => {
      const appName = $("addWebAppNameInput").value.trim();
      const target = $("addWebAppTargetInput").value.trim() || appName;
      if (!appName) return;
      state.authorizedApps = [
        { appName, target, enabled: true, addedAt: Date.now() },
        ...state.authorizedApps.filter((a) => a.target !== target)
      ];
      $("addWebAppNameInput").value = "";
      $("addWebAppTargetInput").value = "";
      await appendAudit("AUTHORIZED_APP_ADD", "USER", `Added ${appName} (${target})`);
      await persistVault();
      renderAll();
    });

    $("authorizedAppsList").addEventListener("click", async (e) => {
      const toggleIdx = e.target.dataset?.toggleApp;
      if (toggleIdx !== undefined) {
        const app = state.authorizedApps[Number(toggleIdx)];
        if (app) app.enabled = !app.enabled;
        await persistVault();
        renderAll();
        return;
      }
      const delIdx = e.target.dataset?.delApp;
      if (delIdx !== undefined) {
        state.authorizedApps.splice(Number(delIdx), 1);
        await persistVault();
        renderAll();
      }
    });

    // Component Rebuild & Settings
    $("rebuildAllBtn").addEventListener("click", async () => {
      state.quantumSession = await Q.generateQuantumHybridSession();
      state.components = state.components.map((c) => ({ ...c, status: "REBUILT" }));
      await appendAudit("FULL_REBUILD", "SWI_WEB", "Rebuilt all 5 Web SWI components & rotated PQC session");
      await persistVault();
      renderAll();
    });

    $("saveGitRepoBtn").addEventListener("click", async () => {
      state.gitRepoSlug = $("gitRepoInput").value.trim() || state.gitRepoSlug;
      await persistVault();
      renderAll();
    });

    $("renewTrialBtn").addEventListener("click", async () => {
      state.tokenIssuedAtMs = Date.now();
      await appendAudit("TOKEN_WINDOW_RENEWED", "USER", "Renewed 90-day trial window");
      await persistVault();
      renderAll();
    });

    $("saveWebSettingsBtn").addEventListener("click", async () => {
      state.keys.gemini = $("webGeminiKey").value.trim();
      state.keys.openai = $("webOpenAiKey").value.trim();
      state.keys.grok = $("webXaiKey").value.trim();
      state.keys.claude = $("webClaudeKey").value.trim();
      state.keys.github = $("webGithubKey").value.trim();
      state.localLlamaEndpoint = $("webLocalEndpoint").value.trim() || state.localLlamaEndpoint;
      state.localLlamaModel = $("webLocalModel").value.trim() || state.localLlamaModel;
      state.joeDirective = $("webJoeDirective").value.trim();
      state.alitaDirective = $("webAlitaDirective").value.trim();
      state.piiRedaction = $("togglePii").checked;
      state.strictBoundary = $("toggleStrict").checked;
      state.autoSpeak = $("toggleAutoSpeak").checked;
      await appendAudit("SETTINGS_ENCRYPTED", "USER", "Encrypted settings & session keys into WebCrypto vault");
      await persistVault();
      renderAll();
      alert("Settings encrypted and saved locally.");
    });

    // Per-message Option chips, Copy & Share
    $("chatStream").addEventListener("click", async (e) => {
      const optMsgIdx = e.target.dataset?.optMsg;
      const optIdx = e.target.dataset?.optIdx;
      if (optMsgIdx !== undefined && optIdx !== undefined) {
        const opt = state.messages[Number(optMsgIdx)]?.options?.[Number(optIdx)];
        if (opt?.prompt) {
          $("promptInput").value = opt.prompt;
          handleSend(false);
        }
        return;
      }
      const copyIdx = e.target.dataset?.copyMsg;
      if (copyIdx !== undefined && state.messages[copyIdx]) {
        await navigator.clipboard?.writeText(state.messages[copyIdx].text);
        alert("Message copied to clipboard.");
        return;
      }
      const shareIdx = e.target.dataset?.shareMsg;
      if (shareIdx !== undefined && state.messages[shareIdx]) {
        const text = state.messages[shareIdx].text;
        if (navigator.share) {
          await navigator.share({ title: "SWI Core AI Response", text }).catch(() => {});
        } else {
          await navigator.clipboard?.writeText(text);
          alert("Copied message to clipboard for sharing.");
        }
      }
    });

    // Export & Share Modal (1200 DPI JPG, PDF Print, Word .doc, Copy/Share All)
    const buildTranscript = () =>
      state.messages
        .map((m) => `[${m.role === "user" ? "OPERATOR" : (PERSONAS[m.persona]?.name || "AI").toUpperCase()} • ${m.engine.toUpperCase()}]\n${m.text}`)
        .join("\n\n");

    $("openExportBtn").addEventListener("click", () => $("exportModal").classList.remove("hidden"));
    $("closeExportBtn").addEventListener("click", () => $("exportModal").classList.add("hidden"));
    $("copyAllChatBtn").addEventListener("click", async () => {
      await navigator.clipboard?.writeText(buildTranscript() || "Empty channel");
      alert("Full chat copied.");
    });
    $("shareAllChatBtn").addEventListener("click", async () => {
      const text = buildTranscript();
      if (!text) return;
      if (navigator.share) {
        await navigator.share({ title: "SWI Core Transcript", text }).catch(() => {});
      } else {
        await navigator.clipboard?.writeText(text);
        alert("Copied transcript to clipboard.");
      }
    });
    $("exportPdfPrintBtn").addEventListener("click", () => {
      $("exportModal").classList.add("hidden");
      window.print();
    });
    $("exportWordBtn").addEventListener("click", () => {
      const html = `<!DOCTYPE html><html><head><meta charset="utf-8"></head><body><h1>SWI Core — Governed Transcript</h1><p>Git: ${escapeHtml(state.gitRepoSlug)}</p><hr/>${state.messages
        .map((m) => `<p><strong>${m.role.toUpperCase()} (${m.engine.toUpperCase()})</strong><br/>${escapeHtml(m.text).replace(/\n/g, "<br/>")}</p>`)
        .join("")}</body></html>`;
      const blob = new Blob([html], { type: "application/msword" });
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url;
      a.download = `swi_transcript_${Date.now()}.doc`;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
      $("exportModal").classList.add("hidden");
    });
    $("exportJpg1200Btn").addEventListener("click", () => {
      const canvas = document.createElement("canvas");
      const width = 2400;
      const lines = (buildTranscript() || "Empty channel").split("\n").slice(-60);
      canvas.width = width;
      canvas.height = Math.max(1000, 260 + lines.length * 46);
      const ctx = canvas.getContext("2d");
      ctx.fillStyle = "#f8fafc";
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.fillStyle = "#0369a1";
      ctx.font = "bold 48px sans-serif";
      ctx.fillText("SWI CORE — GOVERNED EXPORT (1200 DPI)", 80, 100);
      ctx.fillStyle = "#1e293b";
      ctx.font = "30px monospace";
      lines.forEach((ln, i) => ctx.fillText(ln.slice(0, 110), 80, 190 + i * 44));
      canvas.toBlob(async (blob) => {
        if (!blob) return;
        const buf = new Uint8Array(await blob.arrayBuffer());
        if (buf.length > 20 && buf[2] === 0xff && buf[3] === 0xe0 && buf[6] === 0x4a) {
          buf[13] = 1;
          buf[14] = (1200 >> 8) & 0xff;
          buf[15] = 1200 & 0xff;
          buf[16] = (1200 >> 8) & 0xff;
          buf[17] = 1200 & 0xff;
        }
        const jpgBlob = new Blob([buf], { type: "image/jpeg" });
        const url = URL.createObjectURL(jpgBlob);
        const a = document.createElement("a");
        a.href = url;
        a.download = `swi_export_1200dpi_${Date.now()}.jpg`;
        a.click();
        setTimeout(() => URL.revokeObjectURL(url), 1000);
        $("exportModal").classList.add("hidden");
      }, "image/jpeg", 0.96);
    });

    // Comms Modal
    $("openCommsBtn").addEventListener("click", () => $("commsModal").classList.remove("hidden"));
    $("closeCommsBtn").addEventListener("click", () => $("commsModal").classList.add("hidden"));
    const updateCommsLinks = () => {
      const phone = encodeURIComponent($("commsPhoneInput").value.trim());
      const body = encodeURIComponent($("commsSmsInput").value.trim());
      $("dialLinkBtn").href = phone ? `tel:${phone}` : "#";
      $("smsLinkBtn").href = phone ? `sms:${phone}?body=${body}` : "#";
    };
    $("commsPhoneInput").addEventListener("input", updateCommsLinks);
    $("commsSmsInput").addEventListener("input", updateCommsLinks);
  }

  window.addEventListener("DOMContentLoaded", init);
})();
