package com.github.sqlserverprofiler.models

/**
 * Represents a single profiler event captured from SQL Server Extended Events
 */
data class ProfilerEvent(
    val name: String,                           // Event type (e.g., "sql_batch_completed")
    val timestamp: String,                      // ISO 8601 timestamp
    val values: MutableMap<String, Any> = mutableMapOf()  // Event-specific fields
) {
    /**
     * Get the query text from the event (handles both batch_text and statement fields)
     */
    fun getQueryText(): String {
        return values["batch_text"]?.toString()
            ?: values["statement"]?.toString()
            ?: ""
    }

    /**
     * Get duration in milliseconds (converts from microseconds)
     */
    fun getDurationMs(): Long? {
        val duration = values["duration"]?.toString()?.toLongOrNull()
        return duration?.div(1000)
    }

    /**
     * Get CPU time in milliseconds (converts from microseconds)
     */
    fun getCpuTimeMs(): Long? {
        val cpuTime = values["cpu_time"]?.toString()?.toLongOrNull()
        return cpuTime?.div(1000)
    }
}
