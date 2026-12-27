package io.github.debridread.data

import io.github.debridread.network.MagnetRegistryStore
import io.github.debridread.network.RegistryRecord

class RoomMagnetRegistry(private val dao: MagnetRegistryDao) : MagnetRegistryStore {
    override suspend fun entries(scope: String): List<RegistryRecord> =
        dao.entries(scope).map { RegistryRecord(it.identity, it.providerId, it.infoHash) }

    override suspend fun save(scope: String, identity: String, providerId: String, infoHash: String?) {
        dao.save(MagnetRegistryEntity(scope, identity, providerId, infoHash))
    }

    override suspend fun remove(scope: String, identity: String) {
        dao.remove(scope, identity)
    }
}
