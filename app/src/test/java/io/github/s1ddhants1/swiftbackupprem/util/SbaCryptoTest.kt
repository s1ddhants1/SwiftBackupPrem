package io.github.s1ddhants1.swiftbackupprem.util

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.CRC32

class SbaCryptoTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }

    @Test
    fun testArgon2idRfc9106Vector() {
        val password = ByteArray(32) { 0x01 }
        val salt = ByteArray(16) { 0x02 }
        val actual = SbaCrypto.argon2id(
            password = password,
            salt = salt,
            iterations = 3,
            memoryKiB = 32,
            parallelism = 4,
            outputLen = 32
        )
        assertEquals(
            "03aab965c12001c9d7d0d2de33192c0494b684bb148196d73c1df1acaf6d0c2e",
            bytesToHex(actual)
        )
    }

    @Test
    fun testAegis256KatVector() {
        val key = hexToBytes("1001000000000000000000000000000000000000000000000000000000000000")
        val nonce = hexToBytes("1000020000000000000000000000000000000000000000000000000000000000")
        val aad = ByteArray(0)
        val pt = ByteArray(16)

        val ctAndTag = SbaCrypto.aegis256Encrypt(key, nonce, aad, pt)
        assertEquals(pt.size + 16, ctAndTag.size)
        assertEquals(
            "754fc3d8c973246dcc6d741412a4b2363fe91994768b332ed7f570a19ec5896e",
            bytesToHex(ctAndTag)
        )

        val decrypted = SbaCrypto.aegis256Decrypt(key, nonce, aad, ctAndTag)
        assertArrayEquals(pt, decrypted)

        val tampered = ctAndTag.copyOf().apply { this[0] = (this[0].toInt() xor 1).toByte() }
        assertNull(SbaCrypto.aegis256Decrypt(key, nonce, aad, tampered))
    }

    @Test
    fun testAegis128X2KatVector() {
        val key = hexToBytes("000102030405060708090a0b0c0d0e0f")
        val nonce = hexToBytes("101112131415161718191a1b1c1d1e1f")

        val emptyCt = SbaCrypto.aegis128x2Encrypt(key, nonce, ByteArray(0), ByteArray(0))
        assertEquals("63117dc57756e402819a82e13eca8379", bytesToHex(emptyCt))
        assertArrayEquals(ByteArray(0), SbaCrypto.aegis128x2Decrypt(key, nonce, ByteArray(0), emptyCt))

        val aad = hexToBytes("0102030401020304")
        val pt = hexToBytes("04050607".repeat(30))

        val ctAndTag = SbaCrypto.aegis128x2Encrypt(key, nonce, aad, pt)
        assertEquals(pt.size + 16, ctAndTag.size)
        assertEquals(
            "5795544301997f93621b278809d6331b" +
                "3bfa6f18e90db12c4aa35965b5e98c5f" +
                "c6fb4e54bcb6111842c20637252eff74" +
                "7cb3a8f85b37de80919a589fe0f24872" +
                "bc926360696739e05520647e390989e1" +
                "eb5fd42f99678a0276a498f8c454761c" +
                "9d6aacb647ad56be62b29c22cd4b5761" +
                "b38f43d5a5ee062f" +
                "1aebc200804f405cab637f2adebb6d77",
            bytesToHex(ctAndTag)
        )

        val decrypted = SbaCrypto.aegis128x2Decrypt(key, nonce, aad, ctAndTag)
        assertArrayEquals(pt, decrypted)

        val tampered = ctAndTag.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        assertNull(SbaCrypto.aegis128x2Decrypt(key, nonce, aad, tampered))
    }

    @Test
    fun testAegisRoundtripPartialChunks() {
        val key256 = ByteArray(32) { (it * 7 + 3).toByte() }
        val nonce256 = ByteArray(32) { (it * 11 + 5).toByte() }
        val key128 = ByteArray(16) { (it * 5 + 1).toByte() }
        val nonce128 = ByteArray(16) { (it * 3 + 9).toByte() }
        val aad = "SBA1-aad-check".toByteArray(StandardCharsets.UTF_8)

        for (len in listOf(0, 1, 15, 16, 17, 31, 32, 33, 100)) {
            val pt = ByteArray(len) { (it * 13 + 2).toByte() }
            val ct256 = SbaCrypto.aegis256Encrypt(key256, nonce256, aad, pt)
            assertArrayEquals(pt, SbaCrypto.aegis256Decrypt(key256, nonce256, aad, ct256))

            val ct128 = SbaCrypto.aegis128x2Encrypt(key128, nonce128, aad, pt)
            assertArrayEquals(pt, SbaCrypto.aegis128x2Decrypt(key128, nonce128, aad, ct128))
        }
    }

    private fun buildEncryptedSba1File(
        destFile: File,
        password: String,
        encryptionMethod: Int,
        entryName: String,
        plainPayload: ByteArray,
        tarSize: Long,
        isZstd: Boolean,
        chunkSize: Int = 4096
    ) {
        val salt = ByteArray(16) { (it + 1).toByte() }
        val nonceSeed = ByteArray(16) { (it + 33).toByte() }
        val keyLen = if (encryptionMethod == SbaCrypto.ENCRYPTION_AEGIS_128X2) 16 else 32
        val key = SbaCrypto.argon2id(
            password = password.toByteArray(StandardCharsets.UTF_8),
            salt = salt,
            iterations = 1,
            memoryKiB = 16384,
            parallelism = 1,
            outputLen = keyLen
        )
        val keyCheckDomain = if (encryptionMethod == SbaCrypto.ENCRYPTION_AEGIS_128X2) {
            "SBA1-AEGIS128X2-key-check-v1"
        } else {
            "SBA1-AEGIS256-key-check-v1"
        }
        val keyCheck = MessageDigest.getInstance("SHA-256").run {
            update(keyCheckDomain.toByteArray(StandardCharsets.US_ASCII))
            update(key)
            update(salt)
            update(nonceSeed)
            digest().copyOfRange(0, 16)
        }

        val isAegis256 = encryptionMethod == SbaCrypto.ENCRYPTION_AEGIS_256
        val nonceDomain = if (isAegis256) "SBA1-AEGIS256-entry-chunk-nonce-v1" else "SBA1-AEGIS128X2-entry-chunk-nonce-v1"
        val aadDomain = if (isAegis256) "SBA1-AEGIS256-entry-chunk-aad-v1" else "SBA1-AEGIS128X2-entry-chunk-aad-v1"
        val nonceLen = if (isAegis256) 32 else 16

        val encryptedPayload = ByteArrayOutputStream()
        var offset = 0
        var chunkIndex = 0L
        while (offset < plainPayload.size) {
            val plainLen = minOf(chunkSize, plainPayload.size - offset)
            val chunkPt = plainPayload.copyOfRange(offset, offset + plainLen)
            val nonce = SbaCrypto.deriveChunkNonce(nonceDomain, nonceSeed, 0L, entryName, chunkIndex, nonceLen)
            val aad = SbaCrypto.buildChunkAad(aadDomain, 0L, entryName, chunkIndex, plainLen.toLong())
            val ct = if (isAegis256) {
                SbaCrypto.aegis256Encrypt(key, nonce, aad, chunkPt)
            } else {
                SbaCrypto.aegis128x2Encrypt(key, nonce, aad, chunkPt)
            }
            encryptedPayload.write(ct)
            offset += plainLen
            chunkIndex++
        }
        val storedBytes = encryptedPayload.toByteArray()

        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
        val archiveFlags = (if (isZstd) 1 else 0) or 2
        val entryFlags = (if (isZstd) 3 else 1) or 20
        val fileHeader = ByteArray(144)
        System.arraycopy(byteArrayOf(0x53, 0x42, 0x41, 0x31), 0, fileHeader, 0, 4)
        writeU16BE(fileHeader, 4, 2)
        writeU16BE(fileHeader, 6, 144)
        writeI32BE(fileHeader, 8, archiveFlags)
        writeI64BE(fileHeader, 12, 1730000000000L)
        writeU16BE(fileHeader, 20, if (isZstd) 1 else 0)
        writeU16BE(fileHeader, 22, if (isZstd) 3 else 0)
        writeU16BE(fileHeader, 24, encryptionMethod)
        writeU16BE(fileHeader, 26, SbaCrypto.KDF_ARGON2ID)
        writeU16BE(fileHeader, 28, 1)
        writeU16BE(fileHeader, 30, 16)
        writeU16BE(fileHeader, 32, 16)
        writeU16BE(fileHeader, 34, 16)
        System.arraycopy(keyCheck, 0, fileHeader, 36, 16)
        System.arraycopy(salt, 0, fileHeader, 52, 16)
        System.arraycopy(nonceSeed, 0, fileHeader, 68, 16)
        writeI32BE(fileHeader, 88, chunkSize)
        writeI32BE(fileHeader, 92, 16384)
        writeU16BE(fileHeader, 96, 1)

        val entryHeader = ByteArray(24 + nameBytes.size)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x45, 0x31), 0, entryHeader, 0, 4)
        writeU16BE(entryHeader, 4, 24)
        writeI32BE(entryHeader, 8, entryFlags)
        writeU16BE(entryHeader, 12, nameBytes.size)
        System.arraycopy(nameBytes, 0, entryHeader, 24, nameBytes.size)

        val payloadOffset = (fileHeader.size + entryHeader.size).toLong()
        val indexOffset = payloadOffset + storedBytes.size.toLong()
        val indexBytes = ByteArray(16 + 108 + nameBytes.size)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x49, 0x31), 0, indexBytes, 0, 4)
        writeU16BE(indexBytes, 4, 16)
        writeU16BE(indexBytes, 6, 2)
        writeI32BE(indexBytes, 8, 1)
        writeI64BE(indexBytes, 16, fileHeader.size.toLong())
        writeI64BE(indexBytes, 24, payloadOffset)
        writeI64BE(indexBytes, 32, storedBytes.size.toLong())
        writeI64BE(indexBytes, 40, plainPayload.size.toLong())
        writeI64BE(indexBytes, 48, tarSize)
        writeI32BE(indexBytes, 56, entryFlags)
        writeU16BE(indexBytes, 60, nameBytes.size)
        System.arraycopy(nameBytes, 0, indexBytes, 124, nameBytes.size)

        val indexCrc = CRC32().apply { update(indexBytes) }.value.toInt()
        val footerBytes = ByteArray(32)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x46, 0x31), 0, footerBytes, 0, 4)
        writeU16BE(footerBytes, 4, 32)
        writeU16BE(footerBytes, 6, 2)
        writeI64BE(footerBytes, 8, indexOffset)
        writeI64BE(footerBytes, 16, indexBytes.size.toLong())
        writeI32BE(footerBytes, 24, indexCrc)
        val footerCrc = CRC32().apply { update(footerBytes, 0, 28) }.value.toInt()
        writeI32BE(footerBytes, 28, footerCrc)

        destFile.outputStream().use { out ->
            out.write(fileHeader)
            out.write(entryHeader)
            out.write(storedBytes)
            out.write(indexBytes)
            out.write(footerBytes)
        }
    }

    @Test
    fun testMigrateEncryptedSba1AppBackupsInBatch_toPortableAndUnencrypted() {
        val sourceDir = tempFolder.newFolder("sba_src")
        val portableOut = tempFolder.newFolder("sba_portable")
        val unencOut = tempFolder.newFolder("sba_unenc")
        val uid = "test_firebase_uid_for_sba1_98765"
        val sourceKey = BackupCrypto.deriveConcealKey(uid)

        val apps = listOf("com.sba.first", "com.sba.second")
        apps.forEachIndexed { idx, pkg ->
            val appDir = File(sourceDir, "$pkg/20261129-00$idx").apply { mkdirs() }
            val metaJson = JSONObject().apply {
                put("packageName", pkg)
                put("name", "App $idx")
                put("versionCode", 10L + idx)
                put("versionName", "2.$idx")
            }
            val encUid = BackupCrypto.concealEncrypt(uid, sourceKey)
            val encMeta = BackupCrypto.concealEncrypt(metaJson.toString(), sourceKey)
            File(appDir, "$pkg.xml").writeText("v1:::$encUid:::$encMeta", StandardCharsets.UTF_8)
            File(appDir, "$pkg.app").writeText("APK_$pkg")

            val password = SbaCrypto.murmurHash3x64_128Hex(uid.reversed() + pkg.replace(".", "").reversed())
            val payload = ByteArray(5000) { ((it + idx) and 0xff).toByte() }
            val encMethod = if (idx == 0) SbaCrypto.ENCRYPTION_AEGIS_256 else SbaCrypto.ENCRYPTION_AEGIS_128X2
            buildEncryptedSba1File(
                destFile = File(appDir, "$pkg.dat"),
                password = password,
                encryptionMethod = encMethod,
                entryName = "data",
                plainPayload = payload,
                tarSize = 8192L,
                isZstd = true
            )
        }

        val portableResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = uid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
                targetDir = portableOut
            )
        )
        assertTrue(portableResult.success)
        assertEquals(2, portableResult.totalAppsMigrated)

        apps.forEachIndexed { idx, pkg ->
            val extracted = File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_data.tar.zst")
            assertTrue("Expected decrypted .tar.zst for $pkg", extracted.exists())
            assertFalse(File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_data.sba").exists())
            val expected = ByteArray(5000) { ((it + idx) and 0xff).toByte() }
            assertArrayEquals(expected, extracted.readBytes())
            val meta = JSONObject(File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_metadata.json").readText())
            assertFalse(meta.getBoolean("isDataEncrypted"))
        }

        val unencResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = uid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.Unencrypted(),
                targetDir = unencOut
            )
        )
        assertTrue(unencResult.success)
        assertEquals(2, unencResult.totalAppsMigrated)

        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        apps.forEachIndexed { idx, pkg ->
            val destDat = File(unencOut, "SwiftBackup/accounts/$anonHash/backups/apps/local/$pkg/20261129-00$idx/$pkg.dat")
            assertTrue(destDat.exists())
            val info = Sba1Parser.parse(destDat)
            assertNotNull(info)
            assertFalse(info!!.header.isEncrypted)
            assertTrue(info.header.isZstdCompressed)

            val extractedPayload = tempFolder.newFile("unenc_verify_$idx.tar.zst")
            Sba1Parser.extractFirstEntryPayload(destDat, extractedPayload)
            val expected = ByteArray(5000) { ((it + idx) and 0xff).toByte() }
            assertArrayEquals(expected, extractedPayload.readBytes())

            val xml = JSONObject(File(destDat.parentFile, "$pkg.xml").readText())
            assertFalse(xml.getBoolean("isDataEncrypted"))
            assertFalse(xml.has("dataEncryptionMethod"))
        }
    }

    @Test
    fun testMurmurHash3x64_128MatchesReference() {
        assertEquals(
            "00000000000000000000000000000000",
            SbaCrypto.murmurHash3x64_128Hex("")
        )
        val uid = "test_uid_98765"
        val pkg = "com.sba.first"
        val derived = SbaCrypto.murmurHash3x64_128Hex(uid.reversed() + pkg.replace(".", "").reversed())
        assertEquals("2da5d062af00d799cca311b481e4d297", derived)
        val candidates = SbaCrypto.candidatePasswords(uid, pkg)
        assertTrue(candidates.contains(derived))
        assertTrue(candidates.contains(SbaCrypto.murmurHash3x64_128Hex(uid.reversed())))
        assertTrue(candidates.contains(uid))
    }

    @Test
    fun testMigrateEncryptedSba1FolderBackup() {
        val sourceDir = tempFolder.newFolder("sba_fld_src")
        val portableOut = tempFolder.newFolder("sba_fld_portable")
        val unencOut = tempFolder.newFolder("sba_fld_unenc")
        val uid = "folder_owner_uid_4242"

        val folderDir = File(sourceDir, "Folder-docs").apply { mkdirs() }
        val payload = ByteArray(4500) { ((it * 3 + 7) and 0xff).toByte() }
        val folderPassword = SbaCrypto.murmurHash3x64_128Hex(uid.reversed())
        buildEncryptedSba1File(
            destFile = File(folderDir, "folder-base.fld"),
            password = folderPassword,
            encryptionMethod = SbaCrypto.ENCRYPTION_AEGIS_256,
            entryName = "folder",
            plainPayload = payload,
            tarSize = 8192L,
            isZstd = false
        )

        val portableResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = uid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
                targetDir = portableOut
            )
        )
        assertTrue(portableResult.success)
        assertEquals(1, portableResult.totalFoldersMigrated)
        val portableTar = File(portableOut, "ExtractedBackups/folders/Folder-docs/Folder-docs.tar")
        assertTrue(portableTar.exists())
        assertArrayEquals(payload, portableTar.readBytes())

        val unencResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = uid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.Unencrypted(),
                targetDir = unencOut
            )
        )
        assertTrue(unencResult.success)
        assertEquals(1, unencResult.totalFoldersMigrated)
        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        val destFld = File(unencOut, "SwiftBackup/accounts/$anonHash/backups/folders/local/Folder-docs/folder-base.fld")
        assertTrue(destFld.exists())
        val info = BackupMigratorEngine.Sba1Parser.parse(destFld)
        assertNotNull(info)
        assertFalse(info!!.header.isEncrypted)
        val extracted = tempFolder.newFile("fld_unenc_payload.tar")
        BackupMigratorEngine.Sba1Parser.extractFirstEntryPayload(destFld, extracted)
        assertArrayEquals(payload, extracted.readBytes())
    }

    @Test
    fun testMigrateEncryptedSba1WrongKeyFallsBackToSba() {
        val sourceDir = tempFolder.newFolder("sba_wrong_src")
        val portableOut = tempFolder.newFolder("sba_wrong_portable")
        val unencOut = tempFolder.newFolder("sba_wrong_unenc")
        val realUid = "real_owner_uid_1111"
        val wrongUid = "wrong_owner_uid_9999"
        val wrongKey = BackupCrypto.deriveConcealKey(wrongUid)

        val pkg = "com.sba.locked"
        val appDir = File(sourceDir, "$pkg/20261129-100").apply { mkdirs() }
        val metaJson = JSONObject().apply {
            put("packageName", pkg)
            put("name", "Locked App")
            put("versionCode", 1L)
            put("versionName", "1.0")
        }
        val encUid = BackupCrypto.concealEncrypt(wrongUid, wrongKey)
        val encMeta = BackupCrypto.concealEncrypt(metaJson.toString(), wrongKey)
        File(appDir, "$pkg.xml").writeText("v1:::$encUid:::$encMeta", StandardCharsets.UTF_8)

        val realPassword = SbaCrypto.murmurHash3x64_128Hex(realUid.reversed() + pkg.replace(".", "").reversed())
        val sourceDat = File(appDir, "$pkg.dat")
        buildEncryptedSba1File(
            destFile = sourceDat,
            password = realPassword,
            encryptionMethod = SbaCrypto.ENCRYPTION_AEGIS_128X2,
            entryName = "data",
            plainPayload = ByteArray(1024) { it.toByte() },
            tarSize = 2048L,
            isZstd = true
        )

        val portableResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = wrongUid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.PortableStandard,
                targetDir = portableOut
            )
        )
        assertTrue(portableResult.success)
        assertEquals(1, portableResult.totalAppsMigrated)
        val sbaFallback = File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_data.sba")
        assertTrue(sbaFallback.exists())
        assertFalse(File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_data.tar.zst").exists())
        assertArrayEquals(sourceDat.readBytes(), sbaFallback.readBytes())
        val portableMeta = JSONObject(File(portableOut, "ExtractedBackups/apps/$pkg/${pkg}_metadata.json").readText())
        assertTrue(portableMeta.getBoolean("isDataEncrypted"))

        val unencResult = BackupMigratorEngine.migrate(
            BackupMigratorEngine.MigrationConfig(
                sourceDir = sourceDir,
                sourceUid = wrongUid,
                targetMode = BackupMigratorEngine.TargetEncryptionMode.Unencrypted(),
                targetDir = unencOut
            )
        )
        assertTrue(unencResult.success)
        val anonHash = BackupMigratorEngine.computeAccountHash(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)
        val copiedDat = File(unencOut, "SwiftBackup/accounts/$anonHash/backups/apps/local/$pkg/20261129-100/$pkg.dat")
        assertTrue(copiedDat.exists())
        assertArrayEquals(sourceDat.readBytes(), copiedDat.readBytes())
        val copiedInfo = BackupMigratorEngine.Sba1Parser.parse(copiedDat)
        assertNotNull(copiedInfo)
        assertTrue(copiedInfo!!.header.isEncrypted)
        val unencXml = JSONObject(File(copiedDat.parentFile, "$pkg.xml").readText())
        assertTrue(unencXml.getBoolean("isDataEncrypted"))
    }

    private fun writeU16BE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 8).toByte()
        b[off + 1] = v.toByte()
    }

    private fun writeI32BE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte()
        b[off + 1] = (v ushr 16).toByte()
        b[off + 2] = (v ushr 8).toByte()
        b[off + 3] = v.toByte()
    }

    private fun writeI64BE(b: ByteArray, off: Int, v: Long) {
        b[off] = (v ushr 56).toByte()
        b[off + 1] = (v ushr 48).toByte()
        b[off + 2] = (v ushr 40).toByte()
        b[off + 3] = (v ushr 32).toByte()
        b[off + 4] = (v ushr 24).toByte()
        b[off + 5] = (v ushr 16).toByte()
        b[off + 6] = (v ushr 8).toByte()
        b[off + 7] = v.toByte()
    }
}
