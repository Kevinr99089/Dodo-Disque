import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

fun main(args: Array<String>) {
    val (resources, dexDir, keystore, output) = args.map(::File)
    val unsigned = File(output.path + ".unsigned")
    ZipOutputStream(unsigned.outputStream()).use { out ->
        fun add(name: String, bytes: ByteArray, stored: Boolean) {
            val entry = ZipEntry(name).apply { time = 315532800000L }
            if (stored) {
                entry.method = ZipEntry.STORED
                entry.size = bytes.size.toLong()
                entry.crc = CRC32().apply { update(bytes) }.value
            }
            out.putNextEntry(entry)
            out.write(bytes)
            out.closeEntry()
        }
        ZipFile(resources).use { zip ->
            zip.entries().asSequence().forEach {
                add(it.name, zip.getInputStream(it).readBytes(), it.method == ZipEntry.STORED)
            }
        }
        dexDir.listFiles { f -> f.extension == "dex" }!!.forEach { add(it.name, it.readBytes(), false) }
    }
    val password = System.getenv("DODO_KEYSTORE_PASSWORD").toCharArray()
    val store = KeyStore.getInstance("PKCS12").apply { keystore.inputStream().use { load(it, password) } }
    val alias = store.aliases().nextElement()
    val signer = ApkSigner.SignerConfig.Builder(
        "dodo", store.getKey(alias, password) as PrivateKey, listOf(store.getCertificate(alias) as X509Certificate),
    ).build()
    ApkSigner.Builder(listOf(signer)).setInputApk(unsigned).setOutputApk(output)
        .setV1SigningEnabled(false).setV2SigningEnabled(true).setV3SigningEnabled(true).build().sign()
    unsigned.delete()
    val result = ApkVerifier.Builder(output).build().verify()
    check(result.isVerified) { result.errors }
    println("${output.name}: ${output.length() / 1024} KB, signature verified, v2=${result.isVerifiedUsingV2Scheme} v3=${result.isVerifiedUsingV3Scheme}")
}
