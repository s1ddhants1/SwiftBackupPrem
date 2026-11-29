package io.github.s1ddhants1.swiftbackupprem.util

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.StandardCharsets

class BackupMigratorEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sourceUid = "test_source_firebase_uid_12345"
    private val targetUid = "test_destination_custom_uid_67890"

    private lateinit var sourceDir: File
    private lateinit var outputDir: File

    @Before
    fun setup() {
        sourceDir = tempFolder.newFolder("source_backups")
        outputDir = tempFolder.newFolder("output_storage")
    }

    @Test
    fun testAccountHashComputation() {
        val hash = BackupMigratorEngine.computeAccountHash(sourceUid)
        assertNotNull(hash)
        assertEquals(16, hash.length)
        assertTrue(hash.all { it.isDigit() || it in 'a'..'f' })

        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        assertEquals(16, anonHash.length)
    }

    @Test
    fun testFindAppBackupDirs() {
        val appDir = File(sourceDir, "com.example.testapp/1724716800000").apply { mkdirs() }
        File(appDir, "com.example.testapp.app").writeText("DUMMY_APK_BYTES")
        File(appDir, "com.example.testapp.dat").writeText("DUMMY_DAT_BYTES")

        val found = BackupMigratorEngine.findAppBackupDirs(sourceDir)
        assertEquals(1, found.size)
        assertEquals("com.example.testapp", found[0].first)
        assertEquals(appDir.absolutePath, found[0].second.absolutePath)
    }

    @Test
    fun testFindFolderBackupDirs() {
        val folderDir = File(sourceDir, "Folder-1724716800000").apply { mkdirs() }
        File(folderDir, "folder-base.fld").writeText("DUMMY_FLD_BYTES")

        val found = BackupMigratorEngine.findFolderBackupDirs(sourceDir)
        assertEquals(1, found.size)
        assertEquals(folderDir.absolutePath, found[0].absolutePath)
    }

    @Test
    fun testMigrateAppBackup_toAnonymous() {
        val pkg = "com.swiftapps.test"
        val backupId = "1724716800000"
        val appDir = File(sourceDir, "$pkg/$backupId").apply { mkdirs() }

        val sourceKey = BackupCrypto.deriveConcealKey(sourceUid)
        val metaJson = JSONObject().apply {
            put("packageName", pkg)
            put("name", "Test Application")
            put("versionCode", 100L)
            put("versionName", "1.0.0")
        }
        val encUid = BackupCrypto.concealEncrypt(sourceUid, sourceKey)
        val encMeta = BackupCrypto.concealEncrypt(metaJson.toString(), sourceKey)
        File(appDir, "$pkg.xml").writeText("v1:::$encUid:::$encMeta", StandardCharsets.UTF_8)

        File(appDir, "$pkg.app").writeText("APK_CONTENT")
        File(appDir, "$pkg.dat").writeText("DATA_CONTENT")

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.Anonymous(),
            targetDir = outputDir
        )

        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(1, result.totalAppsMigrated)

        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        assertEquals(anonHash, result.targetAccountHash)

        val destAppDir = File(outputDir, "SwiftBackup/accounts/$anonHash/backups/apps/local/$pkg/$backupId")
        assertTrue("Destination app dir must exist", destAppDir.exists())

        val destXml = File(destAppDir, "$pkg.xml")
        assertTrue("Destination .xml must exist", destXml.exists())

        val anonKey = BackupCrypto.deriveConcealKey(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        val parts = destXml.readText(StandardCharsets.UTF_8).split(":::").filter { it.isNotBlank() }
        assertEquals(3, parts.size)

        val decUid = String(BackupCrypto.concealDecrypt(parts[1], anonKey), StandardCharsets.UTF_8)
        assertEquals(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID, decUid)

        val decMetaStr = String(BackupCrypto.concealDecrypt(parts[2], anonKey), StandardCharsets.UTF_8)
        val decMetaJson = JSONObject(decMetaStr)
        assertEquals(pkg, decMetaJson.getString("packageName"))
        assertEquals("Test Application", decMetaJson.getString("name"))
        assertTrue(decMetaJson.getBoolean("isDataEncrypted"))
    }

    @Test
    fun testMigrateAppBackup_toCustomUid() {
        val pkg = "org.example.custom"
        val backupId = "1724716900000"
        val appDir = File(sourceDir, "$pkg/$backupId").apply { mkdirs() }

        File(appDir, "$pkg.app").writeText("APK_CONTENT")
        File(appDir, "$pkg.dat").writeText("DATA_CONTENT")
        File(appDir, "$pkg.extdat").writeText("EXT_DATA_CONTENT")

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.Custom(targetUid),
            targetDir = outputDir
        )

        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(1, result.totalAppsMigrated)

        val targetHash = BackupMigratorEngine.computeAccountHash(targetUid)
        assertEquals(targetHash, result.targetAccountHash)

        val destAppDir = File(outputDir, "SwiftBackup/accounts/$targetHash/backups/apps/local/$pkg/$backupId")
        assertTrue(destAppDir.exists())

        val destXml = File(destAppDir, "$pkg.xml")
        assertTrue(destXml.exists())

        val targetKey = BackupCrypto.deriveConcealKey(targetUid)
        val parts = destXml.readText(StandardCharsets.UTF_8).split(":::").filter { it.isNotBlank() }
        val decMetaStr = String(BackupCrypto.concealDecrypt(parts[2], targetKey), StandardCharsets.UTF_8)
        val decJson = JSONObject(decMetaStr)

        assertEquals(pkg, decJson.getString("packageName"))
        assertTrue(decJson.getBoolean("isDataEncrypted"))
        assertTrue(decJson.getBoolean("isExtDataEncrypted"))
    }

    @Test
    fun testMigrateFolderBackup() {
        val folderName = "Folder-999888"
        val folderDir = File(sourceDir, folderName).apply { mkdirs() }
        File(folderDir, "folder-base.fld").writeText("FOLDER_PAYLOAD")

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.Anonymous(),
            targetDir = outputDir
        )

        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(1, result.totalFoldersMigrated)

        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        val destFolderDir = File(outputDir, "SwiftBackup/accounts/$anonHash/backups/folders/local/$folderName")
        assertTrue(destFolderDir.exists())

        val metaFile = File(destFolderDir, "metadata.json")
        assertTrue(metaFile.exists())

        val metaJson = JSONObject(metaFile.readText(StandardCharsets.UTF_8))
        assertEquals("999888", metaJson.getJSONObject("folderItem").getString("id"))
    }

    @Test
    fun testMigrateAppBackup_toUnencrypted() {
        val pkg = "com.unencrypted.test"
        val backupId = "1724717000000"
        val appDir = File(sourceDir, "$pkg/$backupId").apply { mkdirs() }

        val sourceKey = BackupCrypto.deriveConcealKey(sourceUid)
        val plainDataPayload = "COMPRESSED_TAR_STREAM_PAYLOAD_UNENCRYPTED"

        val encBase64 = BackupCrypto.concealEncrypt(plainDataPayload, sourceKey)
        val encRawBytes = Base64Wrapper.decode(encBase64)
        File(appDir, "$pkg.app").writeText("APK_CONTENT")
        File(appDir, "$pkg.dat").writeBytes(encRawBytes)

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.Unencrypted(),
            targetDir = outputDir
        )

        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(1, result.totalAppsMigrated)

        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        val destAppDir = File(outputDir, "SwiftBackup/accounts/$anonHash/backups/apps/local/$pkg/$backupId")
        assertTrue(destAppDir.exists())

        val destDat = File(destAppDir, "$pkg.dat")
        assertTrue(destDat.exists())
        assertEquals(plainDataPayload, destDat.readText(StandardCharsets.UTF_8))

        val destXml = File(destAppDir, "$pkg.xml")
        assertTrue(destXml.exists())
        val xmlContent = destXml.readText(StandardCharsets.UTF_8)
        assertFalse(xmlContent.startsWith("v1:::"))
        val json = JSONObject(xmlContent)
        assertEquals(pkg, json.getString("packageName"))
        assertFalse(json.getBoolean("isDataEncrypted"))
        assertFalse(json.has("dataEncryptionMethod"))
    }

    @Test
    fun testSyncDetectedUidsCreationAndAppend() {
        val testDir = tempFolder.newFolder("sync_target")
        val targetDirs = listOf(testDir)
        val uidFile = File(testDir, ".sbp_detected_uids")

        val initialUids = listOf("uid_alpha_12345678901234567890", "uid_beta_12345678901234567890")
        val result1 = BackupCrypto.syncDetectedUids(null, initialUids, targetDirs)
        assertTrue(uidFile.exists())
        assertEquals(listOf("uid_alpha_12345678901234567890", "uid_beta_12345678901234567890"), result1)
        assertEquals("uid_alpha_12345678901234567890\nuid_beta_12345678901234567890", uidFile.readText(StandardCharsets.UTF_8).trim())

        val newUids = listOf("uid_beta_12345678901234567890", "uid_gamma_12345678901234567890")
        val result2 = BackupCrypto.syncDetectedUids(null, newUids, targetDirs)
        assertEquals(listOf("uid_alpha_12345678901234567890", "uid_beta_12345678901234567890", "uid_gamma_12345678901234567890"), result2)
        assertEquals(
            "uid_alpha_12345678901234567890\nuid_beta_12345678901234567890\nuid_gamma_12345678901234567890",
            uidFile.readText(StandardCharsets.UTF_8).trim()
        )

        uidFile.delete()
        assertFalse(uidFile.exists())
        val result3 = BackupCrypto.syncDetectedUids(null, listOf("uid_delta_12345678901234567890"), targetDirs)
        assertTrue(uidFile.exists())
        assertEquals(listOf("uid_delta_12345678901234567890"), result3)
        assertEquals("uid_delta_12345678901234567890", uidFile.readText(StandardCharsets.UTF_8).trim())
    }

    private fun createEncryptedAppSlices(
        dir: File,
        pkg: String,
        appTitle: String,
        dataContent: String,
        uid: String = sourceUid
    ) {
        val key = BackupCrypto.deriveConcealKey(uid)
        val metaJson = JSONObject().apply {
            put("packageName", pkg)
            put("name", appTitle)
            put("versionCode", 100L)
            put("versionName", "1.0.0")
        }
        val encUid = BackupCrypto.concealEncrypt(uid, key)
        val encMeta = BackupCrypto.concealEncrypt(metaJson.toString(), key)
        File(dir, "$pkg.xml").writeText("v1:::$encUid:::$encMeta", StandardCharsets.UTF_8)

        val encExtra = BackupCrypto.concealEncrypt("{\"ssaid\":\"abc_$pkg\"}", key)
        File(dir, "$pkg.extra").writeText("v1:::$encUid:::$encExtra", StandardCharsets.UTF_8)

        File(dir, "$pkg.app").writeText("APK_$pkg")
        val encDatBytes = Base64Wrapper.decode(BackupCrypto.concealEncrypt(dataContent, key))
        File(dir, "$pkg.dat").writeBytes(encDatBytes)
    }

    @Test
    fun testMigrateBatchFlatFolder_toPortableStandard() {
        val packages = listOf(
            "com.alpha.first" to "Alpha App",
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "im.vector.app" to "Element"
        )
        packages.forEach { (pkg, title) ->
            createEncryptedAppSlices(sourceDir, pkg, title, "DATA_FOR_$pkg")
        }

        val found = BackupMigratorEngine.findAppBackupDirs(sourceDir)
        assertEquals(4, found.size)
        assertEquals(packages.map { it.first }.sorted(), found.map { it.first }.sorted())

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
            targetDir = outputDir
        )
        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(4, result.totalAppsMigrated)

        packages.forEach { (pkg, title) ->
            val appOut = File(outputDir, "ExtractedBackups/apps/$pkg")
            assertTrue("Missing output dir for $pkg", appOut.exists())
            assertEquals("APK_$pkg", File(appOut, "$pkg.apk").readText(StandardCharsets.UTF_8))
            assertEquals("DATA_FOR_$pkg", File(appOut, "${pkg}_data.tar").readText(StandardCharsets.UTF_8))
            val meta = JSONObject(File(appOut, "${pkg}_metadata.json").readText(StandardCharsets.UTF_8))
            assertEquals(pkg, meta.getString("packageName"))
            assertEquals(title, meta.getString("name"))
            assertFalse(meta.getBoolean("isDataEncrypted"))
            val extras = JSONObject(File(appOut, "${pkg}_extras.json").readText(StandardCharsets.UTF_8))
            assertEquals("abc_$pkg", extras.getString("ssaid"))
        }
    }

    @Test
    fun testMigrateNestedDirsWithDottedParentAndAppSuffix_toPortableStandard() {
        val dottedParent = File(sourceDir, "backups.v5").apply { mkdirs() }
        val backup1 = File(dottedParent, "20261129-001").apply { mkdirs() }
        val backup2 = File(dottedParent, "20261129-002").apply { mkdirs() }
        val nestedAppEndingInDotApp = File(sourceDir, "im.vector.app/20261129-003").apply { mkdirs() }

        createEncryptedAppSlices(backup1, "org.first.app", "First App", "DATA_1")
        createEncryptedAppSlices(backup2, "org.second.app", "Second App", "DATA_2")
        createEncryptedAppSlices(nestedAppEndingInDotApp, "im.vector.app", "Element", "DATA_3")

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
            targetDir = outputDir
        )
        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(3, result.totalAppsMigrated)

        assertTrue(File(outputDir, "ExtractedBackups/apps/org.first.app/org.first.app_data.tar").exists())
        assertTrue(File(outputDir, "ExtractedBackups/apps/org.second.app/org.second.app_data.tar").exists())
        assertTrue(File(outputDir, "ExtractedBackups/apps/im.vector.app/im.vector.app_data.tar").exists())
    }

    @Test
    fun testMigrateMultipleVersionsSameApp_toPortableStandard() {
        val pkg = "com.multi.version"
        val dir1 = File(sourceDir, "$pkg/20260101-AA").apply { mkdirs() }
        val dir2 = File(sourceDir, "$pkg/20260201-BB").apply { mkdirs() }
        createEncryptedAppSlices(dir1, pkg, "Multi V1", "DATA_V1")
        createEncryptedAppSlices(dir2, pkg, "Multi V2", "DATA_V2")

        val config = BackupMigratorEngine.MigrationConfig(
            sourceDir = sourceDir,
            sourceUid = sourceUid,
            targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
            targetDir = outputDir
        )
        val result = BackupMigratorEngine.migrate(config)
        assertTrue(result.success)
        assertEquals(2, result.totalAppsMigrated)

        assertEquals(
            "DATA_V1",
            File(outputDir, "ExtractedBackups/apps/$pkg/20260101-AA/${pkg}_data.tar").readText(StandardCharsets.UTF_8)
        )
        assertEquals(
            "DATA_V2",
            File(outputDir, "ExtractedBackups/apps/$pkg/20260201-BB/${pkg}_data.tar").readText(StandardCharsets.UTF_8)
        )
    }
}
