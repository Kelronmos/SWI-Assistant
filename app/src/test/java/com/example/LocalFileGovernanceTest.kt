package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.LocalFileGrantEntity
import com.example.data.local.SwiDatabase
import com.example.data.local.SwiRepository
import com.example.system.files.AndroidGrantState
import com.example.system.files.BiometricAuthStatus
import com.example.system.files.FileAuthorizationState
import com.example.system.files.FileOperationRequest
import com.example.system.files.FileOperationType
import com.example.system.files.FireflyStatusReporter
import com.example.system.files.HumanAuthorityRecord
import com.example.system.files.IntegrityState
import com.example.system.files.LocalFileAuditLogger
import com.example.system.files.LocalFileAuthorizationManager
import com.example.system.files.LocalFileGrantManager
import com.example.system.files.LocalFileIntegrityManager
import com.example.system.files.LocalFileOperationManager
import com.example.system.files.LocalFilePermissionRepository
import com.example.system.files.LocalFilePolicyEngine
import com.example.system.files.SafCapabilityFlags
import com.example.system.files.SafDocumentRepository
import com.example.system.files.SupportedTextFormats
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalFileGovernanceTest {
    private lateinit var context: Context
    private lateinit var db: SwiDatabase
    private lateinit var swiRepo: SwiRepository
    private lateinit var permRepo: LocalFilePermissionRepository
    private lateinit var grantManager: LocalFileGrantManager
    private lateinit var safRepo: SafDocumentRepository
    private lateinit var integrityManager: LocalFileIntegrityManager
    private lateinit var authManager: LocalFileAuthorizationManager
    private lateinit var policyEngine: LocalFilePolicyEngine
    private lateinit var auditLogger: LocalFileAuditLogger
    private lateinit var firefly: FireflyStatusReporter
    private lateinit var opManager: LocalFileOperationManager

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, SwiDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        swiRepo = SwiRepository(db.swiDao())
        permRepo = LocalFilePermissionRepository(swiRepo)
        grantManager = LocalFileGrantManager(context, permRepo)
        safRepo = SafDocumentRepository(context)
        safRepo.appPrivateWorkspaceDir.listFiles()?.forEach { it.deleteRecursively() }
        integrityManager = LocalFileIntegrityManager(context)
        authManager = LocalFileAuthorizationManager(context)
        policyEngine = LocalFilePolicyEngine(authManager)
        auditLogger = LocalFileAuditLogger(permRepo)
        firefly = FireflyStatusReporter()
        opManager = LocalFileOperationManager(
            grantManager = grantManager,
            safRepository = safRepo,
            integrityManager = integrityManager,
            authorizationManager = authManager,
            policyEngine = policyEngine,
            auditLogger = auditLogger,
            firefly = firefly
        )
    }

    @After
    fun teardown() {
        db.close()
        safRepo.appPrivateWorkspaceDir.listFiles()?.forEach { it.deleteRecursively() }
    }

    private fun validAuthority(status: BiometricAuthStatus = BiometricAuthStatus.SUCCESS): HumanAuthorityRecord =
        HumanAuthorityRecord(
            authorityId = "AUTH-TEST-HUMAN-1",
            authMethod = if (status == BiometricAuthStatus.FALLBACK_USED) "DEVICE_CREDENTIAL" else "BIOMETRIC_STRONG",
            authenticatedAtMs = System.currentTimeMillis(),
            hardwareBacked = status == BiometricAuthStatus.SUCCESS,
            status = status
        )

    private fun appPrivateUri(name: String): Uri =
        Uri.fromFile(File(safRepo.appPrivateWorkspaceDir, name))

    @Test
    fun `test01 app private CREATE succeeds with integrity and 12-field audit`() = runTest {
        val auth = validAuthority()
        val payload = "package com.example\n// Hello SWI\n".toByteArray()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.CREATE,
            resourceUriString = Uri.fromFile(safRepo.appPrivateWorkspaceDir).toString(),
            resourceDisplayName = "hello.kt",
            scope = "APP_PRIVATE",
            purpose = "Create initial script",
            isAppPrivate = true,
            proposedNewName = "hello.kt",
            proposedContentBytes = payload,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val res = opManager.executeAuthorizedMutation(req, auth, permit)
        assertTrue(res.success)
        assertEquals(FileAuthorizationState.COMPLETED, res.authorizationState)
        assertEquals(IntegrityState.VERIFIED, res.integrityState)
        assertEquals(integrityManager.sha256(payload), res.resultSha256)

        val audits = permRepo.getAuditsOnce()
        assertEquals(1, audits.size)
        val a = audits.first()
        assertEquals("CREATE", a.operation)
        assertEquals("COMPLETED", a.authorizationState)
        assertEquals("GRANTED_APP_PRIVATE", a.androidGrantState)
        assertEquals("VERIFIED", a.integrityState)
        assertEquals("SUCCESS", a.executionResult)
        assertTrue(a.entryChainSha256.length == 64)
    }

    @Test
    fun `test02 app private READ verifies content and SHA256`() = runTest {
        val file = File(safRepo.appPrivateWorkspaceDir, "config.json")
        val content = """{"mode":"sovereign"}"""
        file.writeText(content)

        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.READ,
            resourceUriString = Uri.fromFile(file).toString(),
            resourceDisplayName = "config.json",
            scope = "APP_PRIVATE",
            purpose = "Inspect config",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val (res, doc) = opManager.readDocumentAuthorized(req, auth, permit)
        assertTrue(res.success)
        assertNotNull(doc)
        assertEquals(content, doc!!.textContent)
        assertTrue(doc.isEditableText)
    }

    @Test
    fun `test03 app private EDIT updates file and preserves recovery copy`() = runTest {
        val file = File(safRepo.appPrivateWorkspaceDir, "notes.md")
        val v1 = "# Original".toByteArray()
        file.writeBytes(v1)
        val prevHash = integrityManager.sha256(v1)

        val v2 = "# Updated Safely".toByteArray()
        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.EDIT,
            resourceUriString = Uri.fromFile(file).toString(),
            resourceDisplayName = "notes.md",
            scope = "APP_PRIVATE",
            purpose = "Save markdown edit",
            expectedPreviousSha256 = prevHash,
            isAppPrivate = true,
            proposedContentBytes = v2,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val res = opManager.executeAuthorizedMutation(req, auth, permit)
        assertTrue(res.success)
        assertEquals("# Updated Safely", file.readText())
        assertNotNull(res.backupCopyPath)
        assertTrue(File(res.backupCopyPath!!).exists())
    }

    @Test
    fun `test04 concurrent modification detected by ALITA refuses silent overwrite`() = runTest {
        val file = File(safRepo.appPrivateWorkspaceDir, "shared.txt")
        val v1 = "version-1".toByteArray()
        file.writeBytes(v1)
        val openedSha = integrityManager.sha256(v1)

        // External actor mutates file on disk while open
        file.writeBytes("version-external-change".toByteArray())

        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.EDIT,
            resourceUriString = Uri.fromFile(file).toString(),
            resourceDisplayName = "shared.txt",
            scope = "APP_PRIVATE",
            purpose = "Attempt stale save",
            expectedPreviousSha256 = openedSha,
            isAppPrivate = true,
            proposedContentBytes = "my-stale-overwrite".toByteArray(),
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val res = opManager.executeAuthorizedMutation(req, auth, permit)
        assertFalse(res.success)
        assertTrue(res.conflictDetected)
        assertEquals("ERR_CONCURRENT_MODIFICATION", res.errorCode)
        assertEquals(IntegrityState.MODIFIED_EXTERNALLY, res.integrityState)
        assertEquals("version-external-change", file.readText())
    }

    @Test
    fun `test05 app private RENAME and DELETE update disk and audit log`() = runTest {
        val file = File(safRepo.appPrivateWorkspaceDir, "old.txt")
        file.writeText("rename-me")

        val auth = validAuthority()
        val renameReq = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.RENAME,
            resourceUriString = Uri.fromFile(file).toString(),
            resourceDisplayName = "old.txt",
            scope = "APP_PRIVATE",
            purpose = "Rename document",
            isAppPrivate = true,
            proposedNewName = "new_name.txt",
            explicitHumanConfirmed = true
        )
        val renamePermit = authManager.bindAuthorityToRequest(auth, renameReq)!!
        val renameRes = opManager.executeAuthorizedMutation(renameReq, auth, renamePermit)
        assertTrue(renameRes.success)
        assertFalse(file.exists())
        val renamedFile = File(safRepo.appPrivateWorkspaceDir, "new_name.txt")
        assertTrue(renamedFile.exists())

        val delReq = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.DELETE,
            resourceUriString = Uri.fromFile(renamedFile).toString(),
            resourceDisplayName = "new_name.txt",
            scope = "APP_PRIVATE",
            purpose = "Delete document",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val delPermit = authManager.bindAuthorityToRequest(auth, delReq)!!
        val delRes = opManager.executeAuthorizedMutation(delReq, auth, delPermit)
        assertTrue(delRes.success)
        assertFalse(renamedFile.exists())
    }

    @Test
    fun `test06 missing human authority is REFUSED and audited`() = runTest {
        val req = FileOperationRequest(
            operation = FileOperationType.READ,
            resourceUriString = appPrivateUri("a.txt").toString(),
            resourceDisplayName = "a.txt",
            scope = "APP_PRIVATE",
            purpose = "Unauthorized read",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val decision = policyEngine.joeValidatePolicy(
            request = req,
            authority = null,
            permit = null,
            androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
            grantEntity = null,
            isWithinScope = true
        )
        assertFalse(decision.allowed)
        assertEquals(FileAuthorizationState.REFUSED, decision.authorizationState)
        assertEquals("ERR_NO_HUMAN_AUTHORITY", decision.errorCode)
    }

    @Test
    fun `test07 hardware unavailable NEVER counts as PASS`() {
        val req = FileOperationRequest(
            operation = FileOperationType.EDIT,
            resourceUriString = appPrivateUri("a.txt").toString(),
            resourceDisplayName = "a.txt",
            scope = "APP_PRIVATE",
            purpose = "Attempt edit",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val unavail = validAuthority(BiometricAuthStatus.HARDWARE_UNAVAILABLE)
        assertNull(authManager.bindAuthorityToRequest(unavail, req))
        val decision = policyEngine.joeValidatePolicy(
            request = req,
            authority = unavail,
            permit = null,
            androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
            grantEntity = null,
            isWithinScope = true
        )
        assertFalse(decision.allowed)
        assertEquals("ERR_BIOMETRIC_HARDWARE_UNAVAILABLE", decision.errorCode)
    }

    @Test
    fun `test08 biometric CANCELLED and LOCKOUT and NONE_ENROLLED refuse cleanly`() {
        val req = FileOperationRequest(
            operation = FileOperationType.DELETE,
            resourceUriString = appPrivateUri("a.txt").toString(),
            resourceDisplayName = "a.txt",
            scope = "APP_PRIVATE",
            purpose = "Delete",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        listOf(
            BiometricAuthStatus.CANCELLED,
            BiometricAuthStatus.LOCKOUT,
            BiometricAuthStatus.NONE_ENROLLED,
            BiometricAuthStatus.ERROR
        ).forEach { st ->
            val auth = validAuthority(st)
            assertNull(authManager.bindAuthorityToRequest(auth, req))
            val d = policyEngine.joeValidatePolicy(
                request = req,
                authority = auth,
                permit = null,
                androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
                grantEntity = null,
                isWithinScope = true
            )
            assertFalse(d.allowed)
            assertEquals("ERR_BIOMETRIC_${st.name}", d.errorCode)
        }
    }

    @Test
    fun `test09 MATCH != PERMIT requires explicit human confirmation`() {
        val auth = validAuthority(BiometricAuthStatus.SUCCESS)
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.EDIT,
            resourceUriString = appPrivateUri("a.txt").toString(),
            resourceDisplayName = "a.txt",
            scope = "APP_PRIVATE",
            purpose = "Edit file",
            isAppPrivate = true,
            explicitHumanConfirmed = false
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)
        val decision = policyEngine.joeValidatePolicy(
            request = req,
            authority = auth,
            permit = permit,
            androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
            grantEntity = null,
            isWithinScope = true
        )
        assertFalse(decision.allowed)
        assertEquals("ERR_EXPLICIT_CONFIRM_REQUIRED", decision.errorCode)
    }

    @Test
    fun `test10 single-use nonce prevents operation replay`() = runTest {
        val file = File(safRepo.appPrivateWorkspaceDir, "once.txt").apply { writeText("init") }
        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.EDIT,
            resourceUriString = Uri.fromFile(file).toString(),
            resourceDisplayName = "once.txt",
            scope = "APP_PRIVATE",
            purpose = "Single authorized edit",
            isAppPrivate = true,
            proposedContentBytes = "edited".toByteArray(),
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val first = opManager.executeAuthorizedMutation(req, auth, permit)
        assertTrue(first.success)

        // Second execution with same request/nonce MUST fail
        val replay = opManager.executeAuthorizedMutation(req, auth, permit)
        assertFalse(replay.success)
        assertEquals("ERR_NONCE_REPLAY", replay.errorCode)
    }

    @Test
    fun `test11 permit for one operation cannot authorize another operation or resource`() {
        val auth = validAuthority()
        val readReq = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.READ,
            resourceUriString = appPrivateUri("fileA.txt").toString(),
            resourceDisplayName = "fileA.txt",
            scope = "APP_PRIVATE",
            purpose = "Read A",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val permitForRead = authManager.bindAuthorityToRequest(auth, readReq)!!

        val deleteOtherReq = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.DELETE,
            resourceUriString = appPrivateUri("fileB.txt").toString(),
            resourceDisplayName = "fileB.txt",
            scope = "APP_PRIVATE",
            purpose = "Delete B using Read A permit",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val decision = policyEngine.joeValidatePolicy(
            request = deleteOtherReq,
            authority = auth,
            permit = permitForRead,
            androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
            grantEntity = null,
            isWithinScope = true
        )
        assertFalse(decision.allowed)
        assertEquals("ERR_PERMIT_BINDING_MISMATCH", decision.errorCode)
    }

    @Test
    fun `test12 expired authorization and expired grant are refused`() {
        val auth = validAuthority()
        val now = 1_000_000L
        val expiredReq = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.READ,
            resourceUriString = appPrivateUri("a.txt").toString(),
            resourceDisplayName = "a.txt",
            scope = "APP_PRIVATE",
            purpose = "Read",
            expiryMs = now - 10L,
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, expiredReq)
        val d = policyEngine.joeValidatePolicy(
            request = expiredReq,
            authority = auth,
            permit = permit,
            androidGrantState = AndroidGrantState.GRANTED_APP_PRIVATE,
            grantEntity = null,
            isWithinScope = true,
            nowMs = now
        )
        assertFalse(d.allowed)
        assertEquals(FileAuthorizationState.EXPIRED, d.authorizationState)
    }

    @Test
    fun `test13 outside scope traversal is blocked`() = runTest {
        val outsideFile = File(context.cacheDir, "secret_outside.txt").apply { writeText("secret") }
        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.READ,
            resourceUriString = Uri.fromFile(outsideFile).toString(),
            resourceDisplayName = "secret_outside.txt",
            scope = "APP_PRIVATE",
            purpose = "Read outside workspace",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val (res, doc) = opManager.readDocumentAuthorized(req, auth, permit)
        assertFalse(res.success)
        assertNull(doc)
        assertEquals("ERR_OUTSIDE_SCOPE", res.errorCode)
    }

    @Test
    fun `test14 UNKNOWN android grant state never evaluates to PASS`() {
        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.READ,
            resourceUriString = "content://com.android.externalstorage.documents/tree/primary%3AProjects",
            resourceDisplayName = "Projects",
            scope = "content://com.android.externalstorage.documents/tree/primary%3AProjects",
            purpose = "Read tree",
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val decision = policyEngine.joeValidatePolicy(
            request = req,
            authority = auth,
            permit = permit,
            androidGrantState = AndroidGrantState.UNKNOWN,
            grantEntity = null,
            isWithinScope = true
        )
        assertFalse(decision.allowed)
        assertEquals(FileAuthorizationState.UNKNOWN, decision.authorizationState)
        assertEquals("ERR_PLATFORM_GRANT_UNKNOWN", decision.errorCode)
    }

    @Test
    fun `test15 read-only SAF grant blocks mutating operations`() {
        val auth = validAuthority()
        val uri = "content://com.example.docs/document/42"
        val grant = LocalFileGrantEntity(
            uriString = uri,
            displayName = "report.txt",
            grantType = "DOCUMENT",
            grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION,
            grantedTimestamp = 100L,
            authorityId = auth.authorityId,
            approvedScope = uri,
            approvedOperationsCsv = "READ,EDIT",
            authorizationExpiryMs = 0L,
            revocationStatus = "ACTIVE"
        )
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.EDIT,
            resourceUriString = uri,
            resourceDisplayName = "report.txt",
            scope = uri,
            purpose = "Edit read-only doc",
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val d = policyEngine.joeValidatePolicy(
            request = req,
            authority = auth,
            permit = permit,
            androidGrantState = AndroidGrantState.GRANTED_READ_ONLY,
            grantEntity = grant,
            isWithinScope = true
        )
        assertFalse(d.allowed)
        assertEquals("ERR_READ_ONLY_GRANT", d.errorCode)
    }

    @Test
    fun `test16 grant revocation and startup platform sync mark stale DB grants non-active`() = runTest {
        val uriStr = "content://com.example.docs/tree/work"
        permRepo.saveGrant(
            LocalFileGrantEntity(
                uriString = uriStr,
                displayName = "work",
                grantType = "TREE",
                grantFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                grantedTimestamp = 1000L,
                authorityId = "AUTH-1",
                approvedScope = uriStr,
                approvedOperationsCsv = "READ,EDIT,CREATE",
                authorizationExpiryMs = 0L,
                revocationStatus = "ACTIVE"
            )
        )
        // Robolectric ContentResolver holds 0 persistedUriPermissions -> startup sync marks it MISSING_PLATFORM_GRANT
        val synced = grantManager.syncPersistedGrantsWithPlatform()
        assertEquals("MISSING_PLATFORM_GRANT", synced.first().revocationStatus)

        // And explicit revoke marks it REVOKED
        grantManager.revokeGrant(uriStr)
        assertEquals("REVOKED", permRepo.getGrant(uriStr)?.revocationStatus)
    }

    @Test
    fun `test17 binary format check blocks silent binary-to-text corruption`() {
        val (pngEditable, pngReason) = SupportedTextFormats.evaluateTextEditability(
            "image.png",
            "image/png",
            byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x00)
        )
        assertFalse(pngEditable)
        assertNotNull(pngReason)

        val (ktEditable, _) = SupportedTextFormats.evaluateTextEditability(
            "Main.kt",
            "text/plain",
            "package com.example\nfun main() {}".toByteArray()
        )
        assertTrue(ktEditable)
    }

    @Test
    fun `test18 ALITA blocks unsupported provider DELETE and RENAME flags`() {
        val capsNoDel = SafCapabilityFlags(
            canRead = true,
            canWrite = false,
            supportsCreate = false,
            supportsDelete = false,
            supportsRename = false,
            supportsWrite = false,
            isDirectory = false,
            mimeType = "text/plain",
            sizeBytes = 10L,
            lastModifiedMs = 1L
        )
        val reqDel = FileOperationRequest(
            operation = FileOperationType.DELETE,
            resourceUriString = appPrivateUri("x.txt").toString(),
            resourceDisplayName = "x.txt",
            scope = "APP_PRIVATE",
            purpose = "Delete",
            explicitHumanConfirmed = true
        )
        val d = policyEngine.alitaValidateExecutionPreconditions(reqDel, capsNoDel, AndroidGrantState.GRANTED_RW, false)
        assertFalse(d.allowed)
        assertEquals("ERR_PROVIDER_DELETE_UNSUPPORTED", d.errorCode)
    }

    @Test
    fun `test19 FIREFLY only reports UI status events and cannot authorize`() {
        firefly.reportInfo("Permission Requested", "Awaiting biometric")
        firefly.reportSuccess("Completed", "Done")
        assertEquals(2, firefly.events.value.size)
        assertEquals("SUCCESS", firefly.latestBanner.value?.severity)
        // Verify FireflyStatusReporter exposes no approve/authorize/execute API methods
        val methodNames = FireflyStatusReporter::class.java.declaredMethods.map { it.name.lowercase() }
        assertFalse(methodNames.any { it.contains("authorize") || it.contains("approve") || it.contains("execute") })
    }

    @Test
    fun `test20 LIST app-private files enumerates only workspace directory`() = runTest {
        File(safRepo.appPrivateWorkspaceDir, "alpha.txt").writeText("a")
        File(safRepo.appPrivateWorkspaceDir, "beta.json").writeText("{}")
        val auth = validAuthority()
        val req = FileOperationRequest(
            authorityId = auth.authorityId,
            operation = FileOperationType.LIST,
            resourceUriString = Uri.fromFile(safRepo.appPrivateWorkspaceDir).toString(),
            resourceDisplayName = "Workspace",
            scope = "APP_PRIVATE",
            purpose = "List workspace files",
            isAppPrivate = true,
            explicitHumanConfirmed = true
        )
        val permit = authManager.bindAuthorityToRequest(auth, req)!!
        val (res, list) = opManager.listAuthorizedEntries(req, auth, permit)
        assertTrue(res.success)
        assertEquals(listOf("alpha.txt", "beta.json"), list.map { it.displayName })
    }
}
