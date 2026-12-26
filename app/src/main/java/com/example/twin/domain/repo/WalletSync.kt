package com.example.twin.domain.repo

const val WALLET_COINS_MAX = 1_000_000
const val WALLET_MAX_SKINS = 100
const val WALLET_MAX_APPLIED_DEVICES = 20
const val WALLET_SKIN_ID_MAX_LEN = 64

data class WalletCoinBatch(
    val uid: String,
    val deviceId: String,
    val seq: Long,
    val delta: Long
)

data class LocalWalletSnapshot(
    val deviceId: String,
    val coins: Int,
    val ownedSkinIds: Set<String>,
    val equippedOrbId: String,
    val equippedDirty: Boolean,
    val pendingBatch: WalletCoinBatch?
)

data class CloudWalletSnapshot(
    val coins: Int,
    val ownedSkinIds: Set<String>,
    val equippedOrbId: String
)

interface WalletSyncBridge {
    suspend fun prepareSyncBatch(uid: String): LocalWalletSnapshot
    suspend fun applySyncResult(
        uid: String,
        appliedBatchSeq: Long?,
        cloud: CloudWalletSnapshot,
        syncedEquippedOrbId: String
    )
    suspend fun parkPendingBatchForSignOut(uid: String)
    suspend fun clearWalletForSignOut()
    suspend fun deletePendingBatch(uid: String)
}
