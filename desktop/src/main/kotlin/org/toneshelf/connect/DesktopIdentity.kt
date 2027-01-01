package org.toneshelf.connect

import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Date
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

internal fun desktopIdentity(root: File): KeyStore.PrivateKeyEntry {
    val store = KeyStore.getInstance("PKCS12")
    val file = File(root,"identity.p12")
    val password = charArrayOf()
    if (file.exists()) {
        file.inputStream().use { store.load(it,password) }
    } else {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        val name = X500Name("CN=ToneShelf")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(name, BigInteger(128, SecureRandom()), Date(now - 86400000),
            Date(now + 630720000000L),name,pair.public)
        val signed = builder.build(JcaContentSignerBuilder("SHA256withECDSA").build(pair.private))
        val cert = JcaX509CertificateConverter().getCertificate(signed)
        store.load(null,null)
        store.setKeyEntry("link",pair.private,password,arrayOf(cert))
        root.mkdirs()
        val temp = Files.createTempFile(root.toPath(),"id-", ".p12")
        try {
            if (temp.fileSystem.supportedFileAttributeViews().contains("posix"))
                Files.setPosixFilePermissions(temp,PosixFilePermissions.fromString("rw-------"))
            Files.newOutputStream(temp).use { store.store(it,password) }
            Files.move(temp,file.toPath())
        } finally { Files.deleteIfExists(temp) }
    }
    return store.getEntry("link",KeyStore.PasswordProtection(password)) as KeyStore.PrivateKeyEntry
}
