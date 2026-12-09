package com.example.readmymi.mqtt

import com.example.readmymi.data.MqttOutboxDao
import com.example.readmymi.data.MqttOutboxEntity

interface MqttOutboxRepository {
    suspend fun insert(entry: MqttOutboxEntity): Long
    suspend fun insertAll(entries: List<MqttOutboxEntity>)
    suspend fun getOldestBatch(limit: Int = 500): List<MqttOutboxEntity>
    suspend fun deleteByIds(ids: List<Long>)
    suspend fun count(): Int
    suspend fun trimToMaxRows(maxRows: Int)
}

class RoomMqttOutboxRepository(private val dao: MqttOutboxDao) : MqttOutboxRepository {
    override suspend fun insert(entry: MqttOutboxEntity): Long = dao.insert(entry)

    override suspend fun insertAll(entries: List<MqttOutboxEntity>) = dao.insertAll(entries)

    override suspend fun getOldestBatch(limit: Int): List<MqttOutboxEntity> = dao.getOldestBatch(limit)

    override suspend fun deleteByIds(ids: List<Long>) = dao.deleteByIds(ids)

    override suspend fun count(): Int = dao.count()

    override suspend fun trimToMaxRows(maxRows: Int) = dao.trimToMaxRows(maxRows)
}
