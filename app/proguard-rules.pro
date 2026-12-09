# Keep Room entities
-keep class com.example.readmymi.data.SensorEntity { *; }
-keep class com.example.readmymi.data.MqttOutboxEntity { *; }

# Keep data classes used in serialization
-keep class com.example.readmymi.SensorData { *; }

# Eclipse Paho MQTT v3 (uses reflection for NLS ResourceBundles and JSR47Logger)
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**

# HelloCharts
-keep class lecho.lib.hellocharts.** { *; }

# Keep Compose-related classes
-keep class androidx.compose.** { *; }

# Standard Android rules
-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
