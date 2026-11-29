package io.github.s1ddhants1.swiftbackupprem.util

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.zip.CRC32

object SbaCrypto {

    const val ENCRYPTION_NONE = 0
    const val ENCRYPTION_7Z_AES = 1
    const val ENCRYPTION_AES_256_GCM = 2
    const val ENCRYPTION_AES_256_GCM_SIV = 3
    const val ENCRYPTION_AEGIS_256 = 4
    const val ENCRYPTION_AEGIS_128X2 = 5

    const val KDF_NONE = 0
    const val KDF_ARGON2ID = 1

    private const val KEY_CHECK_AEGIS256_DOMAIN = "SBA1-AEGIS256-key-check-v1"
    private const val KEY_CHECK_AEGIS128X2_DOMAIN = "SBA1-AEGIS128X2-key-check-v1"
    private const val KEY_CHECK_AESGCM_DOMAIN = "SBA1-AES256GCM-key-check-v1"
    private const val KEY_CHECK_AESGCMSIV_DOMAIN = "SBA1-AES256GCMSIV-key-check-v1"
    private const val KEY_CHECK_7ZAES_DOMAIN = "SBA1-7zAES-key-check-v1"

    private const val AEGIS256_NONCE_DOMAIN = "SBA1-AEGIS256-entry-chunk-nonce-v1"
    private const val AEGIS256_AAD_DOMAIN = "SBA1-AEGIS256-entry-chunk-aad-v1"
    private const val AEGIS128X2_NONCE_DOMAIN = "SBA1-AEGIS128X2-entry-chunk-nonce-v1"
    private const val AEGIS128X2_AAD_DOMAIN = "SBA1-AEGIS128X2-entry-chunk-aad-v1"

    private const val TAG_LEN = 16

    private val C0 = intArrayOf(
        0x00010102, 0x0305080d, 0x15223759, -0x6f16869e
    )
    private val C1 = intArrayOf(
        -0x24c2e7ab, 0x6dc22ff1, 0x20113142, 0x73b528dd
    )

    private val SBOX = intArrayOf(
        0x63, 0x7c, 0x77, 0x7b, 0xf2, 0x6b, 0x6f, 0xc5, 0x30, 0x01, 0x67, 0x2b, 0xfe, 0xd7, 0xab, 0x76,
        0xca, 0x82, 0xc9, 0x7d, 0xfa, 0x59, 0x47, 0xf0, 0xad, 0xd4, 0xa2, 0xaf, 0x9c, 0xa4, 0x72, 0xc0,
        0xb7, 0xfd, 0x93, 0x26, 0x36, 0x3f, 0xf7, 0xcc, 0x34, 0xa5, 0xe5, 0xf1, 0x71, 0xd8, 0x31, 0x15,
        0x04, 0xc7, 0x23, 0xc3, 0x18, 0x96, 0x05, 0x9a, 0x07, 0x12, 0x80, 0xe2, 0xeb, 0x27, 0xb2, 0x75,
        0x09, 0x83, 0x2c, 0x1a, 0x1b, 0x6e, 0x5a, 0xa0, 0x52, 0x3b, 0xd6, 0xb3, 0x29, 0xe3, 0x2f, 0x84,
        0x53, 0xd1, 0x00, 0xed, 0x20, 0xfc, 0xb1, 0x5b, 0x6a, 0xcb, 0xbe, 0x39, 0x4a, 0x4c, 0x58, 0xcf,
        0xd0, 0xef, 0xaa, 0xfb, 0x43, 0x4d, 0x33, 0x85, 0x45, 0xf9, 0x02, 0x7f, 0x50, 0x3c, 0x9f, 0xa8,
        0x51, 0xa3, 0x40, 0x8f, 0x92, 0x9d, 0x38, 0xf5, 0xbc, 0xb6, 0xda, 0x21, 0x10, 0xff, 0xf3, 0xd2,
        0xcd, 0x0c, 0x13, 0xec, 0x5f, 0x97, 0x44, 0x17, 0xc4, 0xa7, 0x7e, 0x3d, 0x64, 0x5d, 0x19, 0x73,
        0x60, 0x81, 0x4f, 0xdc, 0x22, 0x2a, 0x90, 0x88, 0x46, 0xee, 0xb8, 0x14, 0xde, 0x5e, 0x0b, 0xdb,
        0xe0, 0x32, 0x3a, 0x0a, 0x49, 0x06, 0x24, 0x5c, 0xc2, 0xd3, 0xac, 0x62, 0x91, 0x95, 0xe4, 0x79,
        0xe7, 0xc8, 0x37, 0x6d, 0x8d, 0xd5, 0x4e, 0xa9, 0x6c, 0x56, 0xf4, 0xea, 0x65, 0x7a, 0xae, 0x08,
        0xba, 0x78, 0x25, 0x2e, 0x1c, 0xa6, 0xb4, 0xc6, 0xe8, 0xdd, 0x74, 0x1f, 0x4b, 0xbd, 0x8b, 0x8a,
        0x70, 0x3e, 0xb5, 0x66, 0x48, 0x03, 0xf6, 0x0e, 0x61, 0x35, 0x57, 0xb9, 0x86, 0xc1, 0x1d, 0x9e,
        0xe1, 0xf8, 0x98, 0x11, 0x69, 0xd9, 0x8e, 0x94, 0x9b, 0x1e, 0x87, 0xe9, 0xce, 0x55, 0x28, 0xdf,
        0x8c, 0xa1, 0x89, 0x0d, 0xbf, 0xe6, 0x42, 0x68, 0x41, 0x99, 0x2d, 0x0f, 0xb0, 0x54, 0xbb, 0x16
    )

    private val TE0 = IntArray(256)
    private val TE1 = IntArray(256)
    private val TE2 = IntArray(256)
    private val TE3 = IntArray(256)

    init {
        for (i in 0 until 256) {
            val s1 = SBOX[i]
            val s2 = ((s1 shl 1) xor (if ((s1 and 0x80) != 0) 0x1b else 0)) and 0xff
            val s3 = s2 xor s1
            val t = (s2 shl 24) or (s1 shl 16) or (s1 shl 8) or s3
            TE0[i] = t
            TE1[i] = Integer.rotateRight(t, 8)
            TE2[i] = Integer.rotateRight(t, 16)
            TE3[i] = Integer.rotateRight(t, 24)
        }
    }

    private val BLAKE2B_IV = longArrayOf(
        0x6a09e667f3bcc908L, -0x4498517a7b3558c5L, 0x3c6ef372fe94f82bL, -0x5ab00ac5a0e2c90fL,
        0x510e527fade682d1L, -0x64fa9773d4c193e1L, 0x1f83d9abfb41bd6bL, 0x5be0cd19137e2179L
    )

    private val BLAKE2B_SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0),
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3)
    )

    fun murmurHash3x64_128Hex(input: String): String {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        val nBlocks = bytes.size ushr 4
        val c1 = -8663945395140668459L
        val c2 = 5545529020109919103L
        var h1 = 0L
        var h2 = 0L

        for (i in 0 until nBlocks) {
            val offset = i shl 4
            var k1 = readLE64(bytes, offset)
            var k2 = readLE64(bytes, offset + 8)
            k1 *= c1
            k1 = java.lang.Long.rotateLeft(k1, 31)
            k1 *= c2
            h1 = h1 xor k1
            h1 = java.lang.Long.rotateLeft(h1, 27)
            h1 += h2
            h1 = h1 * 5L + 1390208809L

            k2 *= c2
            k2 = java.lang.Long.rotateLeft(k2, 33)
            k2 *= c1
            h2 = h2 xor k2
            h2 = java.lang.Long.rotateLeft(h2, 31)
            h2 += h1
            h2 = h2 * 5L + 944331445L
        }

        val tail = nBlocks shl 4
        val rem = bytes.size - tail
        var k1 = 0L
        var k2 = 0L
        for (i in rem - 1 downTo 8) {
            k2 = (k2 shl 8) or (bytes[tail + i].toLong() and 0xffL)
        }
        if (rem > 8) {
            k2 *= c2
            k2 = java.lang.Long.rotateLeft(k2, 33)
            k2 *= c1
            h2 = h2 xor k2
        }
        for (i in minOf(rem, 8) - 1 downTo 0) {
            k1 = (k1 shl 8) or (bytes[tail + i].toLong() and 0xffL)
        }
        if (rem > 0) {
            k1 *= c1
            k1 = java.lang.Long.rotateLeft(k1, 31)
            k1 *= c2
            h1 = h1 xor k1
        }

        h1 = h1 xor bytes.size.toLong()
        h2 = h2 xor bytes.size.toLong()
        h1 += h2
        h2 += h1
        h1 = fmix64(h1)
        h2 = fmix64(h2)
        h1 += h2
        h2 += h1

        return java.lang.Long.toHexString(h2).padStart(16, '0') +
            java.lang.Long.toHexString(h1).padStart(16, '0')
    }

    private fun fmix64(v: Long): Long {
        var k = v
        k = k xor (k ushr 33)
        k *= -49064778989728563L
        k = k xor (k ushr 33)
        k *= -4265267296055464877L
        k = k xor (k ushr 33)
        return k
    }

    fun candidatePasswords(uid: String, pkgName: String?): List<String> {
        val candidates = LinkedHashSet<String>()
        val uids = LinkedHashSet<String>()
        if (uid.isNotBlank()) uids.add(uid)
        uids.add(BackupMigratorEngine.SWIFT_BACKUP_ANONYMOUS_UID)

        for (candidateUid in uids) {
            if (!pkgName.isNullOrBlank()) {
                val strippedReversed = pkgName.replace(".", "").reversed()
                candidates.add(murmurHash3x64_128Hex(candidateUid.reversed() + strippedReversed))
            }
            candidates.add(murmurHash3x64_128Hex(candidateUid.reversed()))
            candidates.add(candidateUid)
        }
        return candidates.toList()
    }

    fun verifyKeyCheck(
        encryptionMethod: Int,
        key: ByteArray,
        salt: ByteArray,
        nonceSeed: ByteArray,
        expectedKeyCheck: ByteArray
    ): Boolean {
        val domain = when (encryptionMethod) {
            ENCRYPTION_7Z_AES -> KEY_CHECK_7ZAES_DOMAIN
            ENCRYPTION_AES_256_GCM -> KEY_CHECK_AESGCM_DOMAIN
            ENCRYPTION_AES_256_GCM_SIV -> KEY_CHECK_AESGCMSIV_DOMAIN
            ENCRYPTION_AEGIS_256 -> KEY_CHECK_AEGIS256_DOMAIN
            ENCRYPTION_AEGIS_128X2 -> KEY_CHECK_AEGIS128X2_DOMAIN
            else -> return false
        }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(domain.toByteArray(StandardCharsets.US_ASCII))
        digest.update(key)
        digest.update(salt)
        digest.update(nonceSeed)
        val actual = digest.digest().copyOfRange(0, expectedKeyCheck.size)
        return MessageDigest.isEqual(actual, expectedKeyCheck)
    }

    fun resolveArchiveKey(
        header: BackupMigratorEngine.Sba1Parser.SbaHeader,
        sourceUid: String,
        pkgName: String?
    ): ByteArray? {
        if (!header.isEncrypted) return null
        if (header.kdfMethod != KDF_ARGON2ID) return null
        val keyLen = if (header.encryptionMethod == ENCRYPTION_AEGIS_128X2) 16 else 32
        val passwords = candidatePasswords(sourceUid, pkgName)
        for (password in passwords) {
            val key = argon2id(
                password = password.toByteArray(StandardCharsets.UTF_8),
                salt = header.salt,
                iterations = header.kdfIterations,
                memoryKiB = header.kdfMemoryKiB,
                parallelism = header.kdfParallelism,
                outputLen = keyLen
            )
            if (verifyKeyCheck(header.encryptionMethod, key, header.salt, header.nonceSeed, header.keyCheck)) {
                return key
            }
            key.fill(0)
        }
        return null
    }

    fun decryptEntryToFile(
        sourceFile: File,
        header: BackupMigratorEngine.Sba1Parser.SbaHeader,
        entry: BackupMigratorEngine.Sba1Parser.SbaEntry,
        entryOrder: Int,
        key: ByteArray,
        destFile: File
    ): Boolean {
        if (header.encryptionMethod != ENCRYPTION_AEGIS_256 && header.encryptionMethod != ENCRYPTION_AEGIS_128X2) {
            return false
        }
        if (header.chunkSize <= 0) return false
        val isAegis256 = header.encryptionMethod == ENCRYPTION_AEGIS_256
        val nonceDomain = if (isAegis256) AEGIS256_NONCE_DOMAIN else AEGIS128X2_NONCE_DOMAIN
        val aadDomain = if (isAegis256) AEGIS256_AAD_DOMAIN else AEGIS128X2_AAD_DOMAIN
        val nonceLen = if (isAegis256) 32 else 16

        return try {
            RandomAccessFile(sourceFile, "r").use { raf ->
                raf.seek(entry.payloadOffset)
                destFile.outputStream().use { out ->
                    var remainingPlain = entry.compressedSize
                    var remainingStored = entry.storedSize
                    var chunkIndex = 0L
                    while (remainingPlain > 0L) {
                        val plainChunkLen = minOf(remainingPlain, header.chunkSize.toLong()).toInt()
                        val cipherChunkLen = plainChunkLen + TAG_LEN
                        if (remainingStored < cipherChunkLen.toLong()) return false
                        val cipherBuf = ByteArray(cipherChunkLen)
                        raf.readFully(cipherBuf)
                        val nonce = deriveChunkNonce(
                            domain = nonceDomain,
                            nonceSeed = header.nonceSeed,
                            entryOrder = entryOrder.toLong(),
                            entryName = entry.name,
                            chunkIndex = chunkIndex,
                            nonceLen = nonceLen
                        )
                        val aad = buildChunkAad(
                            domain = aadDomain,
                            entryOrder = entryOrder.toLong(),
                            entryName = entry.name,
                            chunkIndex = chunkIndex,
                            plainChunkLen = plainChunkLen.toLong()
                        )
                        val plain = if (isAegis256) {
                            aegis256Decrypt(key, nonce, aad, cipherBuf)
                        } else {
                            aegis128x2Decrypt(key, nonce, aad, cipherBuf)
                        } ?: return false
                        out.write(plain)
                        remainingPlain -= plainChunkLen.toLong()
                        remainingStored -= cipherChunkLen.toLong()
                        chunkIndex++
                    }
                    if (remainingStored != 0L) return false
                }
            }
            true
        } catch (_: Throwable) {
            if (destFile.exists()) destFile.delete()
            false
        }
    }

    fun repackageDecryptedToUnencryptedSba1(
        sourceFile: File,
        header: BackupMigratorEngine.Sba1Parser.SbaHeader,
        entry: BackupMigratorEngine.Sba1Parser.SbaEntry,
        entryOrder: Int,
        key: ByteArray,
        destFile: File
    ): Boolean {
        val tempPayload = File(destFile.parentFile, "${destFile.name}.tmp_payload")
        try {
            if (!decryptEntryToFile(sourceFile, header, entry, entryOrder, key, tempPayload)) {
                return false
            }
            writeUnencryptedSba1(
                destFile = destFile,
                creationTime = header.creationTime,
                compressionMethod = header.compressionMethod,
                compressionLevel = header.compressionLevel,
                entryName = entry.name,
                tarSize = entry.tarSize,
                payloadFile = tempPayload
            )
            return true
        } finally {
            if (tempPayload.exists()) tempPayload.delete()
        }
    }

    fun writeUnencryptedSba1(
        destFile: File,
        creationTime: Long,
        compressionMethod: Int,
        compressionLevel: Int,
        entryName: String,
        tarSize: Long,
        payloadFile: File
    ) {
        val compressedSize = payloadFile.length()
        val isCompressed = compressionMethod == 1
        val archiveFlags = if (isCompressed) 1 else 0
        val entryFlags = if (isCompressed) 3 else 1
        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)

        val fileHeader = ByteArray(96)
        System.arraycopy(byteArrayOf(0x53, 0x42, 0x41, 0x31), 0, fileHeader, 0, 4)
        writeU16BE(fileHeader, 4, 1)
        writeU16BE(fileHeader, 6, 96)
        writeI32BE(fileHeader, 8, archiveFlags)
        writeI64BE(fileHeader, 12, creationTime)
        writeU16BE(fileHeader, 20, compressionMethod)
        writeU16BE(fileHeader, 22, compressionLevel)

        val entryHeader = ByteArray(24 + nameBytes.size)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x45, 0x31), 0, entryHeader, 0, 4)
        writeU16BE(entryHeader, 4, 24)
        writeU16BE(entryHeader, 6, 0)
        writeI32BE(entryHeader, 8, entryFlags)
        writeU16BE(entryHeader, 12, nameBytes.size)
        writeI32BE(entryHeader, 14, 0)
        System.arraycopy(nameBytes, 0, entryHeader, 24, nameBytes.size)

        val entryHeaderOffset = fileHeader.size.toLong()
        val payloadOffset = entryHeaderOffset + entryHeader.size.toLong()
        val indexOffset = payloadOffset + compressedSize

        val indexBytes = ByteArray(16 + 84 + nameBytes.size)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x49, 0x31), 0, indexBytes, 0, 4)
        writeU16BE(indexBytes, 4, 16)
        writeU16BE(indexBytes, 6, 1)
        writeI32BE(indexBytes, 8, 1)
        writeI32BE(indexBytes, 12, 0)

        val rec = 16
        writeI64BE(indexBytes, rec, entryHeaderOffset)
        writeI64BE(indexBytes, rec + 8, payloadOffset)
        writeI64BE(indexBytes, rec + 16, compressedSize)
        writeI64BE(indexBytes, rec + 24, compressedSize)
        writeI64BE(indexBytes, rec + 32, tarSize)
        writeI32BE(indexBytes, rec + 40, entryFlags)
        writeU16BE(indexBytes, rec + 44, nameBytes.size)
        System.arraycopy(nameBytes, 0, indexBytes, rec + 84, nameBytes.size)

        val indexCrc = CRC32().apply { update(indexBytes) }.value.toInt()
        val footerBytes = ByteArray(32)
        System.arraycopy(byteArrayOf(0x53, 0x41, 0x46, 0x31), 0, footerBytes, 0, 4)
        writeU16BE(footerBytes, 4, 32)
        writeU16BE(footerBytes, 6, 1)
        writeI64BE(footerBytes, 8, indexOffset)
        writeI64BE(footerBytes, 16, indexBytes.size.toLong())
        writeI32BE(footerBytes, 24, indexCrc)
        val footerCrc = CRC32().apply { update(footerBytes, 0, 28) }.value.toInt()
        writeI32BE(footerBytes, 28, footerCrc)

        destFile.outputStream().use { out ->
            out.write(fileHeader)
            out.write(entryHeader)
            payloadFile.inputStream().use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                }
            }
            out.write(indexBytes)
            out.write(footerBytes)
        }
    }

    fun deriveChunkNonce(
        domain: String,
        nonceSeed: ByteArray,
        entryOrder: Long,
        entryName: String,
        chunkIndex: Long,
        nonceLen: Int
    ): ByteArray {
        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(domain.toByteArray(StandardCharsets.US_ASCII))
        digest.update(nonceSeed)
        digest.update(be64(entryOrder))
        digest.update(be32(nameBytes.size))
        digest.update(nameBytes)
        digest.update(be64(chunkIndex))
        return digest.digest().copyOfRange(0, nonceLen)
    }

    fun buildChunkAad(
        domain: String,
        entryOrder: Long,
        entryName: String,
        chunkIndex: Long,
        plainChunkLen: Long
    ): ByteArray {
        val domainBytes = domain.toByteArray(StandardCharsets.US_ASCII)
        val nameBytes = entryName.toByteArray(StandardCharsets.UTF_8)
        val out = ByteArrayOutputStream(domainBytes.size + nameBytes.size + 28)
        out.write(domainBytes)
        out.write(be64(entryOrder))
        out.write(be32(nameBytes.size))
        out.write(nameBytes)
        out.write(be64(chunkIndex))
        out.write(be64(plainChunkLen))
        return out.toByteArray()
    }

    fun aegis256Encrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        plaintext: ByteArray
    ): ByteArray {
        require(key.size == 32 && nonce.size == 32)
        val state = Aegis256State(key, nonce)
        absorbAad256(state, aad)
        val output = ByteArray(plaintext.size + TAG_LEN)
        var offset = 0
        while (offset + 16 <= plaintext.size) {
            state.enc(output, offset, plaintext, offset)
            offset += 16
        }
        val rem = plaintext.size - offset
        if (rem > 0) {
            val padded = ByteArray(16)
            System.arraycopy(plaintext, offset, padded, 0, rem)
            val tmpOut = ByteArray(16)
            state.enc(tmpOut, 0, padded, 0)
            System.arraycopy(tmpOut, 0, output, offset, rem)
        }
        val tag = state.finalizeTag(aad.size.toLong() * 8L, plaintext.size.toLong() * 8L)
        System.arraycopy(tag, 0, output, plaintext.size, TAG_LEN)
        return output
    }

    fun aegis256Decrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        ciphertextAndTag: ByteArray
    ): ByteArray? {
        if (key.size != 32 || nonce.size != 32 || ciphertextAndTag.size < TAG_LEN) return null
        val ptLen = ciphertextAndTag.size - TAG_LEN
        val state = Aegis256State(key, nonce)
        absorbAad256(state, aad)
        val plaintext = ByteArray(ptLen)
        var offset = 0
        while (offset + 16 <= ptLen) {
            state.dec(plaintext, offset, ciphertextAndTag, offset)
            offset += 16
        }
        val rem = ptLen - offset
        if (rem > 0) {
            val tmpIn = ByteArray(16)
            System.arraycopy(ciphertextAndTag, offset, tmpIn, 0, rem)
            val tmpOut = ByteArray(16)
            state.decPartial(tmpOut, tmpIn, rem)
            System.arraycopy(tmpOut, 0, plaintext, offset, rem)
        }
        val expectedTag = state.finalizeTag(aad.size.toLong() * 8L, ptLen.toLong() * 8L)
        val actualTag = ciphertextAndTag.copyOfRange(ptLen, ciphertextAndTag.size)
        if (!MessageDigest.isEqual(expectedTag, actualTag)) {
            plaintext.fill(0)
            return null
        }
        return plaintext
    }

    private fun absorbAad256(state: Aegis256State, aad: ByteArray) {
        var offset = 0
        while (offset + 16 <= aad.size) {
            state.updateBlock(aad, offset)
            offset += 16
        }
        val rem = aad.size - offset
        if (rem > 0) {
            val padded = ByteArray(16)
            System.arraycopy(aad, offset, padded, 0, rem)
            state.updateBlock(padded, 0)
        }
    }

    fun aegis128x2Encrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        plaintext: ByteArray
    ): ByteArray {
        require(key.size == 16 && nonce.size == 16)
        val state = Aegis128X2State(key, nonce)
        absorbAad128X2(state, aad)
        val output = ByteArray(plaintext.size + TAG_LEN)
        var offset = 0
        while (offset + 64 <= plaintext.size) {
            state.enc(output, offset, plaintext, offset)
            offset += 64
        }
        val rem = plaintext.size - offset
        if (rem > 0) {
            val padded = ByteArray(64)
            System.arraycopy(plaintext, offset, padded, 0, rem)
            val tmpOut = ByteArray(64)
            state.enc(tmpOut, 0, padded, 0)
            System.arraycopy(tmpOut, 0, output, offset, rem)
        }
        val tag = state.finalizeTag(aad.size.toLong() * 8L, plaintext.size.toLong() * 8L)
        System.arraycopy(tag, 0, output, plaintext.size, TAG_LEN)
        return output
    }

    fun aegis128x2Decrypt(
        key: ByteArray,
        nonce: ByteArray,
        aad: ByteArray,
        ciphertextAndTag: ByteArray
    ): ByteArray? {
        if (key.size != 16 || nonce.size != 16 || ciphertextAndTag.size < TAG_LEN) return null
        val ptLen = ciphertextAndTag.size - TAG_LEN
        val state = Aegis128X2State(key, nonce)
        absorbAad128X2(state, aad)
        val plaintext = ByteArray(ptLen)
        var offset = 0
        while (offset + 64 <= ptLen) {
            state.dec(plaintext, offset, ciphertextAndTag, offset)
            offset += 64
        }
        val rem = ptLen - offset
        if (rem > 0) {
            val tmpIn = ByteArray(64)
            System.arraycopy(ciphertextAndTag, offset, tmpIn, 0, rem)
            val tmpOut = ByteArray(64)
            state.decPartial(tmpOut, tmpIn, rem)
            System.arraycopy(tmpOut, 0, plaintext, offset, rem)
        }
        val expectedTag = state.finalizeTag(aad.size.toLong() * 8L, ptLen.toLong() * 8L)
        val actualTag = ciphertextAndTag.copyOfRange(ptLen, ciphertextAndTag.size)
        if (!MessageDigest.isEqual(expectedTag, actualTag)) {
            plaintext.fill(0)
            return null
        }
        return plaintext
    }

    private fun absorbAad128X2(state: Aegis128X2State, aad: ByteArray) {
        var offset = 0
        while (offset + 64 <= aad.size) {
            state.updateBlocks(aad, offset)
            offset += 64
        }
        val rem = aad.size - offset
        if (rem > 0) {
            val padded = ByteArray(64)
            System.arraycopy(aad, offset, padded, 0, rem)
            state.updateBlocks(padded, 0)
        }
    }

    private class Aegis256State(key: ByteArray, nonce: ByteArray) {
        private val s = IntArray(24)

        init {
            val k0 = IntArray(4)
            val k1 = IntArray(4)
            val n0 = IntArray(4)
            val n1 = IntArray(4)
            readBlockBE(key, 0, k0, 0)
            readBlockBE(key, 16, k1, 0)
            readBlockBE(nonce, 0, n0, 0)
            readBlockBE(nonce, 16, n1, 0)

            val k0n0 = IntArray(4) { k0[it] xor n0[it] }
            val k1n1 = IntArray(4) { k1[it] xor n1[it] }
            for (i in 0 until 4) {
                s[i] = k0n0[i]
                s[4 + i] = k1n1[i]
                s[8 + i] = C1[i]
                s[12 + i] = C0[i]
                s[16 + i] = k0[i] xor C0[i]
                s[20 + i] = k1[i] xor C1[i]
            }
            for (r in 0 until 4) {
                updateWords(k0[0], k0[1], k0[2], k0[3])
                updateWords(k1[0], k1[1], k1[2], k1[3])
                updateWords(k0n0[0], k0n0[1], k0n0[2], k0n0[3])
                updateWords(k1n1[0], k1n1[1], k1n1[2], k1n1[3])
            }
        }

        fun updateBlock(data: ByteArray, offset: Int) {
            updateWords(
                readBE32(data, offset),
                readBE32(data, offset + 4),
                readBE32(data, offset + 8),
                readBE32(data, offset + 12)
            )
        }

        fun enc(out: ByteArray, outOff: Int, inp: ByteArray, inOff: Int) {
            val m0 = readBE32(inp, inOff)
            val m1 = readBE32(inp, inOff + 4)
            val m2 = readBE32(inp, inOff + 8)
            val m3 = readBE32(inp, inOff + 12)
            val z0 = s[4] xor s[16] xor s[20] xor (s[8] and s[12])
            val z1 = s[5] xor s[17] xor s[21] xor (s[9] and s[13])
            val z2 = s[6] xor s[18] xor s[22] xor (s[10] and s[14])
            val z3 = s[7] xor s[19] xor s[23] xor (s[11] and s[15])
            updateWords(m0, m1, m2, m3)
            writeBE32(out, outOff, m0 xor z0)
            writeBE32(out, outOff + 4, m1 xor z1)
            writeBE32(out, outOff + 8, m2 xor z2)
            writeBE32(out, outOff + 12, m3 xor z3)
        }

        fun dec(out: ByteArray, outOff: Int, inp: ByteArray, inOff: Int) {
            val c0 = readBE32(inp, inOff)
            val c1 = readBE32(inp, inOff + 4)
            val c2 = readBE32(inp, inOff + 8)
            val c3 = readBE32(inp, inOff + 12)
            val m0 = c0 xor (s[4] xor s[16] xor s[20] xor (s[8] and s[12]))
            val m1 = c1 xor (s[5] xor s[17] xor s[21] xor (s[9] and s[13]))
            val m2 = c2 xor (s[6] xor s[18] xor s[22] xor (s[10] and s[14]))
            val m3 = c3 xor (s[7] xor s[19] xor s[23] xor (s[11] and s[15]))
            updateWords(m0, m1, m2, m3)
            writeBE32(out, outOff, m0)
            writeBE32(out, outOff + 4, m1)
            writeBE32(out, outOff + 8, m2)
            writeBE32(out, outOff + 12, m3)
        }

        fun decPartial(out: ByteArray, paddedIn: ByteArray, len: Int) {
            val c0 = readBE32(paddedIn, 0)
            val c1 = readBE32(paddedIn, 4)
            val c2 = readBE32(paddedIn, 8)
            val c3 = readBE32(paddedIn, 12)
            writeBE32(out, 0, c0 xor (s[4] xor s[16] xor s[20] xor (s[8] and s[12])))
            writeBE32(out, 4, c1 xor (s[5] xor s[17] xor s[21] xor (s[9] and s[13])))
            writeBE32(out, 8, c2 xor (s[6] xor s[18] xor s[22] xor (s[10] and s[14])))
            writeBE32(out, 12, c3 xor (s[7] xor s[19] xor s[23] xor (s[11] and s[15])))
            for (i in len until 16) out[i] = 0
            updateBlock(out, 0)
        }

        fun finalizeTag(adBits: Long, msgBits: Long): ByteArray {
            val t = ByteArray(16)
            writeI64LE(t, 0, adBits)
            writeI64LE(t, 8, msgBits)
            val t0 = s[12] xor readBE32(t, 0)
            val t1 = s[13] xor readBE32(t, 4)
            val t2 = s[14] xor readBE32(t, 8)
            val t3 = s[15] xor readBE32(t, 12)
            for (r in 0 until 7) {
                updateWords(t0, t1, t2, t3)
            }
            val tag = ByteArray(16)
            for (i in 0 until 4) {
                val w = s[i] xor s[4 + i] xor s[8 + i] xor s[12 + i] xor s[16 + i] xor s[20 + i]
                writeBE32(tag, i * 4, w)
            }
            return tag
        }

        private fun updateWords(m0: Int, m1: Int, m2: Int, m3: Int) {
            val t0 = s[20]
            val t1 = s[21]
            val t2 = s[22]
            val t3 = s[23]
            for (idx in 5 downTo 1) {
                val src = (idx - 1) * 4
                val dst = idx * 4
                aesRound(s, src, s[dst], s[dst + 1], s[dst + 2], s[dst + 3], s, dst)
            }
            aesRoundWords(t0, t1, t2, t3, s[0] xor m0, s[1] xor m1, s[2] xor m2, s[3] xor m3, s, 0)
        }
    }

    private class Aegis128X2State(key: ByteArray, nonce: ByteArray) {
        private val s = IntArray(64)

        init {
            val k = IntArray(4)
            val n = IntArray(4)
            readBlockBE(key, 0, k, 0)
            readBlockBE(nonce, 0, n, 0)
            val kn = IntArray(4) { k[it] xor n[it] }

            for (lane in 0 until 2) {
                val base = lane * 32
                val ctx0 = (lane shl 24) or (1 shl 16)
                for (i in 0 until 4) {
                    val ctxWord = if (i == 0) ctx0 else 0
                    s[base + i] = kn[i]
                    s[base + 4 + i] = C1[i]
                    s[base + 8 + i] = C0[i]
                    s[base + 12 + i] = C1[i] xor ctxWord
                    s[base + 16 + i] = kn[i]
                    s[base + 20 + i] = k[i] xor C0[i]
                    s[base + 24 + i] = k[i] xor C1[i]
                    s[base + 28 + i] = k[i] xor C0[i] xor ctxWord
                }
            }
            for (r in 0 until 10) {
                updateLaneTwoBlocks(
                    0,
                    n[0], n[1], n[2], n[3],
                    k[0], k[1], k[2], k[3]
                )
                updateLaneTwoBlocks(
                    1,
                    n[0], n[1], n[2], n[3],
                    k[0], k[1], k[2], k[3]
                )
                if (r < 9) {
                    s[12] = s[12] xor 0x00010000
                    s[44] = s[44] xor 0x01010000
                    s[28] = s[28] xor 0x00010000
                    s[60] = s[60] xor 0x01010000
                }
            }
        }

        fun updateBlocks(data: ByteArray, offset: Int) {
            updateLaneTwoBlocks(
                0,
                readBE32(data, offset),
                readBE32(data, offset + 4),
                readBE32(data, offset + 8),
                readBE32(data, offset + 12),
                readBE32(data, offset + 32),
                readBE32(data, offset + 36),
                readBE32(data, offset + 40),
                readBE32(data, offset + 44)
            )
            updateLaneTwoBlocks(
                1,
                readBE32(data, offset + 16),
                readBE32(data, offset + 20),
                readBE32(data, offset + 24),
                readBE32(data, offset + 28),
                readBE32(data, offset + 48),
                readBE32(data, offset + 52),
                readBE32(data, offset + 56),
                readBE32(data, offset + 60)
            )
        }

        fun enc(out: ByteArray, outOff: Int, inp: ByteArray, inOff: Int) {
            val m00 = readBE32(inp, inOff)
            val m01 = readBE32(inp, inOff + 4)
            val m02 = readBE32(inp, inOff + 8)
            val m03 = readBE32(inp, inOff + 12)
            val m10 = readBE32(inp, inOff + 16)
            val m11 = readBE32(inp, inOff + 20)
            val m12 = readBE32(inp, inOff + 24)
            val m13 = readBE32(inp, inOff + 28)
            val m20 = readBE32(inp, inOff + 32)
            val m21 = readBE32(inp, inOff + 36)
            val m22 = readBE32(inp, inOff + 40)
            val m23 = readBE32(inp, inOff + 44)
            val m30 = readBE32(inp, inOff + 48)
            val m31 = readBE32(inp, inOff + 52)
            val m32 = readBE32(inp, inOff + 56)
            val m33 = readBE32(inp, inOff + 60)

            val z00 = s[4] xor s[24] xor (s[8] and s[12])
            val z01 = s[5] xor s[25] xor (s[9] and s[13])
            val z02 = s[6] xor s[26] xor (s[10] and s[14])
            val z03 = s[7] xor s[27] xor (s[11] and s[15])

            val z10 = s[36] xor s[56] xor (s[40] and s[44])
            val z11 = s[37] xor s[57] xor (s[41] and s[45])
            val z12 = s[38] xor s[58] xor (s[42] and s[46])
            val z13 = s[39] xor s[59] xor (s[43] and s[47])

            val z20 = s[8] xor s[20] xor (s[24] and s[28])
            val z21 = s[9] xor s[21] xor (s[25] and s[29])
            val z22 = s[10] xor s[22] xor (s[26] and s[30])
            val z23 = s[11] xor s[23] xor (s[27] and s[31])

            val z30 = s[40] xor s[52] xor (s[56] and s[60])
            val z31 = s[41] xor s[53] xor (s[57] and s[61])
            val z32 = s[42] xor s[54] xor (s[58] and s[62])
            val z33 = s[43] xor s[55] xor (s[59] and s[63])

            updateLaneTwoBlocks(0, m00, m01, m02, m03, m20, m21, m22, m23)
            updateLaneTwoBlocks(1, m10, m11, m12, m13, m30, m31, m32, m33)

            writeBE32(out, outOff, m00 xor z00)
            writeBE32(out, outOff + 4, m01 xor z01)
            writeBE32(out, outOff + 8, m02 xor z02)
            writeBE32(out, outOff + 12, m03 xor z03)
            writeBE32(out, outOff + 16, m10 xor z10)
            writeBE32(out, outOff + 20, m11 xor z11)
            writeBE32(out, outOff + 24, m12 xor z12)
            writeBE32(out, outOff + 28, m13 xor z13)
            writeBE32(out, outOff + 32, m20 xor z20)
            writeBE32(out, outOff + 36, m21 xor z21)
            writeBE32(out, outOff + 40, m22 xor z22)
            writeBE32(out, outOff + 44, m23 xor z23)
            writeBE32(out, outOff + 48, m30 xor z30)
            writeBE32(out, outOff + 52, m31 xor z31)
            writeBE32(out, outOff + 56, m32 xor z32)
            writeBE32(out, outOff + 60, m33 xor z33)
        }

        fun dec(out: ByteArray, outOff: Int, inp: ByteArray, inOff: Int) {
            val m00 = readBE32(inp, inOff) xor (s[4] xor s[24] xor (s[8] and s[12]))
            val m01 = readBE32(inp, inOff + 4) xor (s[5] xor s[25] xor (s[9] and s[13]))
            val m02 = readBE32(inp, inOff + 8) xor (s[6] xor s[26] xor (s[10] and s[14]))
            val m03 = readBE32(inp, inOff + 12) xor (s[7] xor s[27] xor (s[11] and s[15]))

            val m10 = readBE32(inp, inOff + 16) xor (s[36] xor s[56] xor (s[40] and s[44]))
            val m11 = readBE32(inp, inOff + 20) xor (s[37] xor s[57] xor (s[41] and s[45]))
            val m12 = readBE32(inp, inOff + 24) xor (s[38] xor s[58] xor (s[42] and s[46]))
            val m13 = readBE32(inp, inOff + 28) xor (s[39] xor s[59] xor (s[43] and s[47]))

            val m20 = readBE32(inp, inOff + 32) xor (s[8] xor s[20] xor (s[24] and s[28]))
            val m21 = readBE32(inp, inOff + 36) xor (s[9] xor s[21] xor (s[25] and s[29]))
            val m22 = readBE32(inp, inOff + 40) xor (s[10] xor s[22] xor (s[26] and s[30]))
            val m23 = readBE32(inp, inOff + 44) xor (s[11] xor s[23] xor (s[27] and s[31]))

            val m30 = readBE32(inp, inOff + 48) xor (s[40] xor s[52] xor (s[56] and s[60]))
            val m31 = readBE32(inp, inOff + 52) xor (s[41] xor s[53] xor (s[57] and s[61]))
            val m32 = readBE32(inp, inOff + 56) xor (s[42] xor s[54] xor (s[58] and s[62]))
            val m33 = readBE32(inp, inOff + 60) xor (s[43] xor s[55] xor (s[59] and s[63]))

            updateLaneTwoBlocks(0, m00, m01, m02, m03, m20, m21, m22, m23)
            updateLaneTwoBlocks(1, m10, m11, m12, m13, m30, m31, m32, m33)

            writeBE32(out, outOff, m00)
            writeBE32(out, outOff + 4, m01)
            writeBE32(out, outOff + 8, m02)
            writeBE32(out, outOff + 12, m03)
            writeBE32(out, outOff + 16, m10)
            writeBE32(out, outOff + 20, m11)
            writeBE32(out, outOff + 24, m12)
            writeBE32(out, outOff + 28, m13)
            writeBE32(out, outOff + 32, m20)
            writeBE32(out, outOff + 36, m21)
            writeBE32(out, outOff + 40, m22)
            writeBE32(out, outOff + 44, m23)
            writeBE32(out, outOff + 48, m30)
            writeBE32(out, outOff + 52, m31)
            writeBE32(out, outOff + 56, m32)
            writeBE32(out, outOff + 60, m33)
        }

        fun decPartial(out: ByteArray, paddedIn: ByteArray, len: Int) {
            writeBE32(out, 0, readBE32(paddedIn, 0) xor (s[4] xor s[24] xor (s[8] and s[12])))
            writeBE32(out, 4, readBE32(paddedIn, 4) xor (s[5] xor s[25] xor (s[9] and s[13])))
            writeBE32(out, 8, readBE32(paddedIn, 8) xor (s[6] xor s[26] xor (s[10] and s[14])))
            writeBE32(out, 12, readBE32(paddedIn, 12) xor (s[7] xor s[27] xor (s[11] and s[15])))

            writeBE32(out, 16, readBE32(paddedIn, 16) xor (s[36] xor s[56] xor (s[40] and s[44])))
            writeBE32(out, 20, readBE32(paddedIn, 20) xor (s[37] xor s[57] xor (s[41] and s[45])))
            writeBE32(out, 24, readBE32(paddedIn, 24) xor (s[38] xor s[58] xor (s[42] and s[46])))
            writeBE32(out, 28, readBE32(paddedIn, 28) xor (s[39] xor s[59] xor (s[43] and s[47])))

            writeBE32(out, 32, readBE32(paddedIn, 32) xor (s[8] xor s[20] xor (s[24] and s[28])))
            writeBE32(out, 36, readBE32(paddedIn, 36) xor (s[9] xor s[21] xor (s[25] and s[29])))
            writeBE32(out, 40, readBE32(paddedIn, 40) xor (s[10] xor s[22] xor (s[26] and s[30])))
            writeBE32(out, 44, readBE32(paddedIn, 44) xor (s[11] xor s[23] xor (s[27] and s[31])))

            writeBE32(out, 48, readBE32(paddedIn, 48) xor (s[40] xor s[52] xor (s[56] and s[60])))
            writeBE32(out, 52, readBE32(paddedIn, 52) xor (s[41] xor s[53] xor (s[57] and s[61])))
            writeBE32(out, 56, readBE32(paddedIn, 56) xor (s[42] xor s[54] xor (s[58] and s[62])))
            writeBE32(out, 60, readBE32(paddedIn, 60) xor (s[43] xor s[55] xor (s[59] and s[63])))

            for (i in len until 64) out[i] = 0
            updateBlocks(out, 0)
        }

        fun finalizeTag(adBits: Long, msgBits: Long): ByteArray {
            val t = ByteArray(16)
            writeI64LE(t, 0, adBits)
            writeI64LE(t, 8, msgBits)
            val tWords = IntArray(4) { readBE32(t, it * 4) }
            val m0 = IntArray(4) { s[8 + it] xor tWords[it] }
            val m1 = IntArray(4) { s[40 + it] xor tWords[it] }
            for (r in 0 until 7) {
                updateLaneTwoBlocks(0, m0[0], m0[1], m0[2], m0[3], m0[0], m0[1], m0[2], m0[3])
                updateLaneTwoBlocks(1, m1[0], m1[1], m1[2], m1[3], m1[0], m1[1], m1[2], m1[3])
            }
            val tag = ByteArray(16)
            for (i in 0 until 4) {
                var w = 0
                for (lane in 0 until 2) {
                    val base = lane * 32
                    w = w xor s[base + i] xor s[base + 4 + i] xor s[base + 8 + i] xor
                        s[base + 12 + i] xor s[base + 16 + i] xor s[base + 20 + i] xor s[base + 24 + i]
                }
                writeBE32(tag, i * 4, w)
            }
            return tag
        }

        private fun updateLaneTwoBlocks(
            lane: Int,
            ma0: Int,
            ma1: Int,
            ma2: Int,
            ma3: Int,
            mb0: Int,
            mb1: Int,
            mb2: Int,
            mb3: Int
        ) {
            val base = lane * 32
            val t0 = s[base + 28]
            val t1 = s[base + 29]
            val t2 = s[base + 30]
            val t3 = s[base + 31]
            for (idx in 7 downTo 1) {
                val src = base + (idx - 1) * 4
                val dst = base + idx * 4
                aesRound(s, src, s[dst], s[dst + 1], s[dst + 2], s[dst + 3], s, dst)
            }
            s[base + 16] = s[base + 16] xor mb0
            s[base + 17] = s[base + 17] xor mb1
            s[base + 18] = s[base + 18] xor mb2
            s[base + 19] = s[base + 19] xor mb3
            aesRoundWords(t0, t1, t2, t3, s[base] xor ma0, s[base + 1] xor ma1, s[base + 2] xor ma2, s[base + 3] xor ma3, s, base)
        }
    }

    private fun aesRound(
        state: IntArray,
        stateOff: Int,
        rk0: Int,
        rk1: Int,
        rk2: Int,
        rk3: Int,
        out: IntArray,
        outOff: Int
    ) {
        aesRoundWords(
            state[stateOff], state[stateOff + 1], state[stateOff + 2], state[stateOff + 3],
            rk0, rk1, rk2, rk3, out, outOff
        )
    }

    private fun aesRoundWords(
        s0: Int,
        s1: Int,
        s2: Int,
        s3: Int,
        rk0: Int,
        rk1: Int,
        rk2: Int,
        rk3: Int,
        out: IntArray,
        outOff: Int
    ) {
        out[outOff] = TE0[(s0 ushr 24) and 0xff] xor TE1[(s1 ushr 16) and 0xff] xor TE2[(s2 ushr 8) and 0xff] xor TE3[s3 and 0xff] xor rk0
        out[outOff + 1] = TE0[(s1 ushr 24) and 0xff] xor TE1[(s2 ushr 16) and 0xff] xor TE2[(s3 ushr 8) and 0xff] xor TE3[s0 and 0xff] xor rk1
        out[outOff + 2] = TE0[(s2 ushr 24) and 0xff] xor TE1[(s3 ushr 16) and 0xff] xor TE2[(s0 ushr 8) and 0xff] xor TE3[s1 and 0xff] xor rk2
        out[outOff + 3] = TE0[(s3 ushr 24) and 0xff] xor TE1[(s0 ushr 16) and 0xff] xor TE2[(s1 ushr 8) and 0xff] xor TE3[s2 and 0xff] xor rk3
    }

    fun argon2id(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        memoryKiB: Int,
        parallelism: Int,
        outputLen: Int
    ): ByteArray {
        val lanes = maxOf(1, parallelism)
        val syncPoints = 4
        var blocks = maxOf(memoryKiB, 2 * syncPoints * lanes)
        val q = (blocks / (lanes * syncPoints)) * syncPoints
        blocks = q * lanes
        val segmentLength = q / syncPoints

        val h0Input = ByteArrayOutputStream(40 + password.size + salt.size)
        h0Input.write(le32(lanes))
        h0Input.write(le32(outputLen))
        h0Input.write(le32(memoryKiB))
        h0Input.write(le32(iterations))
        h0Input.write(le32(0x13))
        h0Input.write(le32(2))
        h0Input.write(le32(password.size))
        h0Input.write(password)
        h0Input.write(le32(salt.size))
        h0Input.write(salt)
        h0Input.write(le32(0))
        h0Input.write(le32(0))
        val h0 = blake2b(h0Input.toByteArray(), 64)

        val mem = LongArray(blocks * 128)
        val seedInput = ByteArray(72)
        System.arraycopy(h0, 0, seedInput, 0, 64)
        for (lane in 0 until lanes) {
            writeI32LE(seedInput, 64, 0)
            writeI32LE(seedInput, 68, lane)
            bytesToLongsLE(argon2HashPrime(seedInput, 1024), mem, lane * q * 128)
            writeI32LE(seedInput, 64, 1)
            writeI32LE(seedInput, 68, lane)
            bytesToLongsLE(argon2HashPrime(seedInput, 1024), mem, (lane * q + 1) * 128)
        }

        val addrInput = LongArray(128)
        val addrZ = LongArray(128)
        val addrBlock = LongArray(128)
        val tmpBlock = LongArray(128)
        val rBlock = LongArray(128)

        for (pass in 0 until iterations) {
            for (slice in 0 until syncPoints) {
                for (lane in 0 until lanes) {
                    val dataIndependent = pass == 0 && slice < 2
                    val startIndex = if (pass == 0 && slice == 0) 2 else 0
                    var addrCounter = 0L

                    fun refreshAddresses() {
                        addrCounter++
                        addrInput.fill(0L)
                        addrInput[0] = pass.toLong()
                        addrInput[1] = lane.toLong()
                        addrInput[2] = slice.toLong()
                        addrInput[3] = blocks.toLong()
                        addrInput[4] = iterations.toLong()
                        addrInput[5] = 2L
                        addrInput[6] = addrCounter
                        compressBlock(null, 0, addrInput, 0, addrZ, 0, false, rBlock)
                        compressBlock(null, 0, addrZ, 0, addrBlock, 0, false, rBlock)
                    }

                    if (dataIndependent && startIndex > 0) {
                        refreshAddresses()
                    }

                    for (index in startIndex until segmentLength) {
                        val currOffset = slice * segmentLength + index
                        val prevOffset = if (currOffset == 0) q - 1 else currOffset - 1
                        val currPos = (lane * q + currOffset) * 128
                        val prevPos = (lane * q + prevOffset) * 128

                        val j1: Long
                        val j2: Long
                        if (dataIndependent) {
                            val addrIdx = index % 128
                            if (addrIdx == 0) {
                                refreshAddresses()
                            }
                            val v = addrBlock[addrIdx]
                            j1 = v and 0xffffffffL
                            j2 = (v ushr 32) and 0xffffffffL
                        } else {
                            val v = mem[prevPos]
                            j1 = v and 0xffffffffL
                            j2 = (v ushr 32) and 0xffffffffL
                        }

                        val refLane = if (pass == 0 && slice == 0) lane else (j2 % lanes.toLong()).toInt()
                        val w = if (pass == 0) {
                            if (slice == 0 || refLane == lane) {
                                slice * segmentLength + index - 1
                            } else {
                                slice * segmentLength + (if (index == 0) -1 else 0)
                            }
                        } else {
                            if (refLane == lane) {
                                q - segmentLength + index - 1
                            } else {
                                q - segmentLength + (if (index == 0) -1 else 0)
                            }
                        }

                        val x = (j1 * j1) ushr 32
                        val y = (w.toLong() * x) ushr 32
                        val zz = w.toLong() - 1L - y
                        val startPos = if (pass == 0) 0 else ((slice + 1) % syncPoints) * segmentLength
                        val refIndex = ((startPos.toLong() + zz) % q.toLong()).toInt()
                        val refPos = (refLane * q + refIndex) * 128

                        compressBlock(mem, prevPos, mem, refPos, mem, currPos, pass != 0, tmpBlock)
                    }
                }
            }
        }

        val finalBlock = LongArray(128)
        for (lane in 0 until lanes) {
            val tailPos = (lane * q + q - 1) * 128
            for (i in 0 until 128) {
                finalBlock[i] = finalBlock[i] xor mem[tailPos + i]
            }
        }
        mem.fill(0L)
        val finalBytes = ByteArray(1024)
        for (i in 0 until 128) {
            writeI64LE(finalBytes, i * 8, finalBlock[i])
        }
        return argon2HashPrime(finalBytes, outputLen)
    }

    private fun compressBlock(
        xArr: LongArray?,
        xOff: Int,
        yArr: LongArray,
        yOff: Int,
        outArr: LongArray,
        outOff: Int,
        xorOut: Boolean,
        r: LongArray
    ) {
        for (i in 0 until 128) {
            r[i] = if (xArr != null) xArr[xOff + i] xor yArr[yOff + i] else yArr[yOff + i]
        }
        val z = LongArray(128)
        System.arraycopy(r, 0, z, 0, 128)

        for (i in 0 until 8) {
            val b = i * 16
            blake2Round(
                z, b, b + 1, b + 2, b + 3, b + 4, b + 5, b + 6, b + 7,
                b + 8, b + 9, b + 10, b + 11, b + 12, b + 13, b + 14, b + 15
            )
        }
        for (i in 0 until 8) {
            val b = i * 2
            blake2Round(
                z, b, b + 1, b + 16, b + 17, b + 32, b + 33, b + 48, b + 49,
                b + 64, b + 65, b + 80, b + 81, b + 96, b + 97, b + 112, b + 113
            )
        }
        if (xorOut) {
            for (i in 0 until 128) {
                outArr[outOff + i] = outArr[outOff + i] xor r[i] xor z[i]
            }
        } else {
            for (i in 0 until 128) {
                outArr[outOff + i] = r[i] xor z[i]
            }
        }
    }

    private fun blake2Round(
        v: LongArray,
        v0: Int, v1: Int, v2: Int, v3: Int, v4: Int, v5: Int, v6: Int, v7: Int,
        v8: Int, v9: Int, v10: Int, v11: Int, v12: Int, v13: Int, v14: Int, v15: Int
    ) {
        gMix(v, v0, v4, v8, v12)
        gMix(v, v1, v5, v9, v13)
        gMix(v, v2, v6, v10, v14)
        gMix(v, v3, v7, v11, v15)
        gMix(v, v0, v5, v10, v15)
        gMix(v, v1, v6, v11, v12)
        gMix(v, v2, v7, v8, v13)
        gMix(v, v3, v4, v9, v14)
    }

    private fun gMix(v: LongArray, a: Int, b: Int, c: Int, d: Int) {
        var va = v[a]
        var vb = v[b]
        var vc = v[c]
        var vd = v[d]

        va += vb + 2L * (va and 0xffffffffL) * (vb and 0xffffffffL)
        vd = java.lang.Long.rotateRight(vd xor va, 32)
        vc += vd + 2L * (vc and 0xffffffffL) * (vd and 0xffffffffL)
        vb = java.lang.Long.rotateRight(vb xor vc, 24)
        va += vb + 2L * (va and 0xffffffffL) * (vb and 0xffffffffL)
        vd = java.lang.Long.rotateRight(vd xor va, 16)
        vc += vd + 2L * (vc and 0xffffffffL) * (vd and 0xffffffffL)
        vb = java.lang.Long.rotateRight(vb xor vc, 63)

        v[a] = va
        v[b] = vb
        v[c] = vc
        v[d] = vd
    }

    private fun argon2HashPrime(input: ByteArray, outLen: Int): ByteArray {
        val prefixed = ByteArray(4 + input.size)
        writeI32LE(prefixed, 0, outLen)
        System.arraycopy(input, 0, prefixed, 4, input.size)
        if (outLen <= 64) {
            return blake2b(prefixed, outLen)
        }
        val out = ByteArray(outLen)
        var v = blake2b(prefixed, 64)
        System.arraycopy(v, 0, out, 0, 32)
        var offset = 32
        val r = ((outLen + 31) / 32) - 2
        for (i in 2..r) {
            v = blake2b(v, 64)
            System.arraycopy(v, 0, out, offset, 32)
            offset += 32
        }
        val lastLen = outLen - 32 * r
        val last = blake2b(v, lastLen)
        System.arraycopy(last, 0, out, offset, lastLen)
        return out
    }

    fun blake2b(input: ByteArray, outLen: Int): ByteArray {
        val h = BLAKE2B_IV.copyOf()
        h[0] = h[0] xor (0x01010000L or outLen.toLong())
        val m = LongArray(16)
        val v = LongArray(16)
        var offset = 0
        var t0 = 0L

        while (input.size - offset > 128) {
            t0 += 128L
            for (i in 0 until 16) {
                m[i] = readLE64(input, offset + i * 8)
            }
            blake2bCompress(h, m, v, t0, 0L, false)
            offset += 128
        }

        val last = ByteArray(128)
        val rem = input.size - offset
        System.arraycopy(input, offset, last, 0, rem)
        t0 += rem.toLong()
        for (i in 0 until 16) {
            m[i] = readLE64(last, i * 8)
        }
        blake2bCompress(h, m, v, t0, 0L, true)

        val full = ByteArray(64)
        for (i in 0 until 8) {
            writeI64LE(full, i * 8, h[i])
        }
        return full.copyOfRange(0, outLen)
    }

    private fun blake2bCompress(
        h: LongArray,
        m: LongArray,
        v: LongArray,
        t0: Long,
        t1: Long,
        isLast: Boolean
    ) {
        System.arraycopy(h, 0, v, 0, 8)
        System.arraycopy(BLAKE2B_IV, 0, v, 8, 8)
        v[12] = v[12] xor t0
        v[13] = v[13] xor t1
        if (isLast) v[14] = v[14].inv()

        for (round in 0 until 12) {
            val s = BLAKE2B_SIGMA[round]
            b2g(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
            b2g(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            b2g(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
            b2g(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            b2g(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
            b2g(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            b2g(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
            b2g(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }
        for (i in 0 until 8) {
            h[i] = h[i] xor v[i] xor v[i + 8]
        }
    }

    private fun b2g(v: LongArray, a: Int, b: Int, c: Int, d: Int, x: Long, y: Long) {
        v[a] += v[b] + x
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 32)
        v[c] += v[d]
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 24)
        v[a] += v[b] + y
        v[d] = java.lang.Long.rotateRight(v[d] xor v[a], 16)
        v[c] += v[d]
        v[b] = java.lang.Long.rotateRight(v[b] xor v[c], 63)
    }

    private fun readBlockBE(src: ByteArray, off: Int, dst: IntArray, dstOff: Int) {
        for (i in 0 until 4) {
            dst[dstOff + i] = readBE32(src, off + i * 4)
        }
    }

    private fun readBE32(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xff) shl 24) or
            ((b[off + 1].toInt() and 0xff) shl 16) or
            ((b[off + 2].toInt() and 0xff) shl 8) or
            (b[off + 3].toInt() and 0xff)

    private fun writeBE32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 24).toByte()
        b[off + 1] = (v ushr 16).toByte()
        b[off + 2] = (v ushr 8).toByte()
        b[off + 3] = v.toByte()
    }

    private fun readLE64(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xffL) or
            ((b[off + 1].toLong() and 0xffL) shl 8) or
            ((b[off + 2].toLong() and 0xffL) shl 16) or
            ((b[off + 3].toLong() and 0xffL) shl 24) or
            ((b[off + 4].toLong() and 0xffL) shl 32) or
            ((b[off + 5].toLong() and 0xffL) shl 40) or
            ((b[off + 6].toLong() and 0xffL) shl 48) or
            ((b[off + 7].toLong() and 0xffL) shl 56)

    private fun writeI32LE(b: ByteArray, off: Int, v: Int) {
        b[off] = v.toByte()
        b[off + 1] = (v ushr 8).toByte()
        b[off + 2] = (v ushr 16).toByte()
        b[off + 3] = (v ushr 24).toByte()
    }

    private fun writeI64LE(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) {
            b[off + i] = (v ushr (i * 8)).toByte()
        }
    }

    private fun bytesToLongsLE(src: ByteArray, dst: LongArray, dstOff: Int) {
        for (i in 0 until src.size / 8) {
            dst[dstOff + i] = readLE64(src, i * 8)
        }
    }

    private fun le32(v: Int): ByteArray = ByteArray(4).also { writeI32LE(it, 0, v) }

    private fun be32(v: Int): ByteArray = ByteArray(4).also { writeBE32(it, 0, v) }

    private fun be64(v: Long): ByteArray = byteArrayOf(
        (v ushr 56).toByte(), (v ushr 48).toByte(), (v ushr 40).toByte(), (v ushr 32).toByte(),
        (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte()
    )

    private fun writeU16BE(b: ByteArray, off: Int, v: Int) {
        b[off] = (v ushr 8).toByte()
        b[off + 1] = v.toByte()
    }

    private fun writeI32BE(b: ByteArray, off: Int, v: Int) {
        writeBE32(b, off, v)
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
