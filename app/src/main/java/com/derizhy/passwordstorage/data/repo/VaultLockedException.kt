package com.derizhy.passwordstorage.data.repo

/** The vault is locked: the database is closed and the DEK is not in memory. */
public class VaultLockedException : IllegalStateException("Vault is locked")
