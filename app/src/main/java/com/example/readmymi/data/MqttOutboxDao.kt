package com.example.readmymi.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface MqttOutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(entry: MqttOutboxEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(entries: List<MqttOutboxEntity>)

    @Query("SELECT * FROM mqtt_outbox ORDER BY timestamp ASC, id ASC LIMIT :limit")
    suspend fun getOldestBatch(limit: Int = 500): List<MqttOutboxEntity>

    @Query("DELETE FROM mqtt_outbox WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT COUNT(*) FROM mqtt_outbox")
    suspend fun count(): Int

    @Query("DELETE FROM mqtt_outbox WHERE timestamp < :cutoffTimestamp")
    suspend fun deleteOlderThan(cutoffTimestamp: Long)

    @Query("DELETE FROM mqtt_outbox WHERE id NOT IN (SELECT id FROM mqtt_outbox ORDER BY timestamp DESC, id DESC LIMIT :maxRows)")
    suspend fun trimToMaxRows(maxRows: Int)

    @Query("DELETE FROM mqtt_outbox")
    suspend fun deleteAll()
}
