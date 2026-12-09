package com.example.readmymi.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "mqtt_outbox",
    indices = [
        Index(value = ["macAddress", "timestamp"], unique = true),
        Index(value = ["timestamp"])
    ]
)
data class MqttOutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val macAddress: String,
    val temperature: Double,
    val humidity: Double,
    val battery: Int,
    val timestamp: Long,
    val isCachedReading: Boolean = false
)
