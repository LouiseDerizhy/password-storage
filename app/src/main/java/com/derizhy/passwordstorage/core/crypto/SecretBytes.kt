package com.derizhy.passwordstorage.core.crypto

/**
 * Owner of a secret byte array (the DEK, a KEK). Call [wipe] (or use `use {}`) when done:
 * it zeroes the array in place and drops the reference. toString() never reveals the content.
 */
public class SecretBytes(bytes: ByteArray) : AutoCloseable {
    private var value: ByteArray? = bytes

    public val isWiped: Boolean get() = value == null

    /** The live backing array (no copy). Do not keep it beyond the owner's lifetime. */
    public fun bytes(): ByteArray = checkNotNull(value) { "SecretBytes already wiped" }

    /** A copy for APIs that take ownership and may clear it (e.g. SQLCipher's open helper). */
    public fun copyBytes(): ByteArray = bytes().copyOf()

    public fun wipe() {
        value?.fill(0)
        value = null
    }

    override fun close(): Unit = wipe()

    override fun toString(): String = "SecretBytes(<redacted>)"
}
