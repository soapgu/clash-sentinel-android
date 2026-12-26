package com.soapgu.clashsentinel.domain.model

enum class TaskType {
    HEALTH_CHECK,
    DIAGNOSE,
    APPLY,
    RESET,
    ROLLBACK,
    AUTO_SWITCH,
}

enum class TaskStatus {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    INTERRUPTED,
}

enum class TaskRecoveryStatus {
    NOT_REQUIRED,
    RECOVERED,
    RECOVERY_FAILED,
    UNKNOWN,
}

data class TaskRecord(
    val id: String,
    val type: TaskType,
    val status: TaskStatus,
    val createdAtEpochMs: Long,
    val startedAtEpochMs: Long? = null,
    val finishedAtEpochMs: Long? = null,
    val inputSummary: String? = null,
    val resultSummary: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val recoveryStatus: TaskRecoveryStatus? = null,
) {
    init {
        require(id.isNotBlank()) { "任务 ID 不能为空" }
    }
}

enum class EventSeverity {
    INFO,
    WARNING,
    ERROR,
    CRITICAL,
}

enum class EventRetention {
    ORDINARY,
    CRITICAL,
}

data class EventRecord(
    val id: Long = 0L,
    val type: String,
    val severity: EventSeverity,
    val retention: EventRetention,
    val summary: String,
    val detailsJson: String? = null,
    val taskId: String? = null,
    val occurredAtEpochMs: Long,
) {
    init {
        require(type.isNotBlank()) { "事件类型不能为空" }
        require(summary.isNotBlank()) { "事件摘要不能为空" }
    }
}
