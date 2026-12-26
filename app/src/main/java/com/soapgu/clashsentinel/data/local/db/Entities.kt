package com.soapgu.clashsentinel.data.local.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.soapgu.clashsentinel.domain.model.DiagnosisCandidate
import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.DiagnosisSnapshot
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.EntryLockState
import com.soapgu.clashsentinel.domain.model.EventRecord
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.HealthSnapshot
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteErrorType
import com.soapgu.clashsentinel.domain.model.SiteResult
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.domain.model.TaskRecord
import com.soapgu.clashsentinel.domain.model.TaskRecoveryStatus
import com.soapgu.clashsentinel.domain.model.TaskStatus
import com.soapgu.clashsentinel.domain.model.TaskType

@Entity(tableName = "health_snapshot")
data class HealthSnapshotEntity(
    @PrimaryKey
    val id: Int = SINGLETON_ID,
    val status: HealthStatus,
    @ColumnInfo(name = "status_detail")
    val statusDetail: HealthStatusDetail?,
    @ColumnInfo(name = "subscription_fingerprint")
    val subscriptionFingerprint: String?,
    val locked: Boolean,
    @ColumnInfo(name = "locked_domain")
    val lockedDomain: String?,
    @ColumnInfo(name = "locked_ip")
    val lockedIp: String?,
    @ColumnInfo(name = "internet_success")
    val internetSuccess: Int?,
    @ColumnInfo(name = "internet_total")
    val internetTotal: Int?,
    @ColumnInfo(name = "consecutive_failures")
    val consecutiveFailures: Int,
    @ColumnInfo(name = "recommended_ip")
    val recommendedIp: String?,
    @ColumnInfo(name = "auto_switch_cooldown_until_ms")
    val autoSwitchCooldownUntilEpochMs: Long?,
    @ColumnInfo(name = "updated_at_ms")
    val updatedAtEpochMs: Long,
) {
    fun toDomain(): HealthSnapshot = HealthSnapshot(
        status = status,
        statusDetail = statusDetail,
        subscriptionFingerprint = subscriptionFingerprint,
        lockState = if (locked && lockedDomain != null && lockedIp != null) {
            EntryLockState.Locked(domain = lockedDomain, ip = lockedIp)
        } else {
            EntryLockState.Unlocked
        },
        internetSuccess = internetSuccess,
        internetTotal = internetTotal,
        consecutiveFailures = consecutiveFailures,
        recommendedIp = recommendedIp,
        autoSwitchCooldownUntilEpochMs = autoSwitchCooldownUntilEpochMs,
        updatedAtEpochMs = updatedAtEpochMs,
    )

    companion object {
        const val SINGLETON_ID = 1

        fun fromDomain(model: HealthSnapshot): HealthSnapshotEntity {
            val lockedState = model.lockState as? EntryLockState.Locked
            return HealthSnapshotEntity(
                id = SINGLETON_ID,
                status = model.status,
                statusDetail = model.statusDetail,
                subscriptionFingerprint = model.subscriptionFingerprint,
                locked = lockedState != null,
                lockedDomain = lockedState?.domain,
                lockedIp = lockedState?.ip,
                internetSuccess = model.internetSuccess,
                internetTotal = model.internetTotal,
                consecutiveFailures = model.consecutiveFailures,
                recommendedIp = model.recommendedIp,
                autoSwitchCooldownUntilEpochMs = model.autoSwitchCooldownUntilEpochMs,
                updatedAtEpochMs = model.updatedAtEpochMs,
            )
        }
    }
}

@Entity(tableName = "site_snapshots")
data class SiteSnapshotEntity(
    @PrimaryKey
    val target: SiteTarget,
    val reachable: Boolean,
    @ColumnInfo(name = "http_status")
    val httpStatus: Int?,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long?,
    @ColumnInfo(name = "error_type")
    val errorType: SiteErrorType?,
    @ColumnInfo(name = "checked_at_ms")
    val checkedAtEpochMs: Long,
    @ColumnInfo(name = "service_status")
    val serviceStatus: ServiceStatus?,
    @ColumnInfo(name = "incident_summary")
    val incidentSummary: String?,
) {
    fun toDomain(): SiteResult = SiteResult(
        target = target,
        reachable = reachable,
        httpStatus = httpStatus,
        durationMs = durationMs,
        errorType = errorType,
        checkedAtEpochMs = checkedAtEpochMs,
        serviceStatus = serviceStatus,
        incidentSummary = incidentSummary,
    )

    companion object {
        fun fromDomain(model: SiteResult): SiteSnapshotEntity = SiteSnapshotEntity(
            target = model.target,
            reachable = model.reachable,
            httpStatus = model.httpStatus,
            durationMs = model.durationMs,
            errorType = model.errorType,
            checkedAtEpochMs = model.checkedAtEpochMs,
            serviceStatus = model.serviceStatus,
            incidentSummary = model.incidentSummary,
        )
    }
}

@Entity(
    tableName = "site_history",
    indices = [Index(value = ["target", "checked_at_ms"])],
)
data class SiteHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val target: SiteTarget,
    val reachable: Boolean,
    @ColumnInfo(name = "http_status")
    val httpStatus: Int?,
    @ColumnInfo(name = "duration_ms")
    val durationMs: Long?,
    @ColumnInfo(name = "error_type")
    val errorType: SiteErrorType?,
    @ColumnInfo(name = "checked_at_ms")
    val checkedAtEpochMs: Long,
    @ColumnInfo(name = "service_status")
    val serviceStatus: ServiceStatus?,
    @ColumnInfo(name = "incident_summary")
    val incidentSummary: String?,
) {
    companion object {
        fun fromDomain(model: SiteResult): SiteHistoryEntity = SiteHistoryEntity(
            target = model.target,
            reachable = model.reachable,
            httpStatus = model.httpStatus,
            durationMs = model.durationMs,
            errorType = model.errorType,
            checkedAtEpochMs = model.checkedAtEpochMs,
            serviceStatus = model.serviceStatus,
            incidentSummary = model.incidentSummary,
        )
    }
}

@Entity(tableName = "diagnosis_snapshots")
data class DiagnosisSnapshotEntity(
    @PrimaryKey
    val id: String,
    val status: DiagnosisStatus,
    @ColumnInfo(name = "generated_at_ms")
    val generatedAtEpochMs: Long,
    @ColumnInfo(name = "saved_at_ms")
    val savedAtEpochMs: Long,
    @ColumnInfo(name = "subscription_fingerprint")
    val subscriptionFingerprint: String?,
    val domain: String?,
    @ColumnInfo(name = "skip_reason")
    val skipReason: DiagnosisSkipReason?,
    val detail: String?,
    @ColumnInfo(name = "tested_ports")
    val testedPorts: List<Int>,
    @ColumnInfo(name = "test_rounds")
    val testRounds: Int,
    @ColumnInfo(name = "recommended_ip")
    val recommendedIp: String?,
) {
    fun toDomain(candidates: List<DiagnosisCandidate>): DiagnosisSnapshot = DiagnosisSnapshot(
        id = id,
        status = status,
        generatedAtEpochMs = generatedAtEpochMs,
        savedAtEpochMs = savedAtEpochMs,
        subscriptionFingerprint = subscriptionFingerprint,
        domain = domain,
        skipReason = skipReason,
        detail = detail,
        testedPorts = testedPorts,
        testRounds = testRounds,
        candidates = candidates,
        recommendedIp = recommendedIp,
    )

    companion object {
        fun fromDomain(model: DiagnosisSnapshot): DiagnosisSnapshotEntity = DiagnosisSnapshotEntity(
            id = model.id,
            status = model.status,
            generatedAtEpochMs = model.generatedAtEpochMs,
            savedAtEpochMs = model.savedAtEpochMs,
            subscriptionFingerprint = model.subscriptionFingerprint,
            domain = model.domain,
            skipReason = model.skipReason,
            detail = model.detail,
            testedPorts = model.testedPorts,
            testRounds = model.testRounds,
            recommendedIp = model.recommendedIp,
        )
    }
}

@Entity(
    tableName = "diagnosis_candidates",
    primaryKeys = ["diagnosis_id", "ip"],
    foreignKeys = [
        ForeignKey(
            entity = DiagnosisSnapshotEntity::class,
            parentColumns = ["id"],
            childColumns = ["diagnosis_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["diagnosis_id"])],
)
data class DiagnosisCandidateEntity(
    @ColumnInfo(name = "diagnosis_id")
    val diagnosisId: String,
    val ip: String,
    val eligible: Boolean,
    val success: Int,
    val total: Int,
    @ColumnInfo(name = "success_rate")
    val successRate: Double,
    @ColumnInfo(name = "average_ms")
    val averageMs: Double,
    @ColumnInfo(name = "failed_ports")
    val failedPorts: List<Int>,
    val sources: List<String>,
    @ColumnInfo(name = "source_labels")
    val sourceLabels: String?,
    @ColumnInfo(name = "rank_order")
    val rankOrder: Int,
) {
    fun toDomain(): DiagnosisCandidate = DiagnosisCandidate(
        ip = ip,
        eligible = eligible,
        success = success,
        total = total,
        successRate = successRate,
        averageMs = averageMs,
        failedPorts = failedPorts,
        sources = sources,
        sourceLabels = sourceLabels,
    )

    companion object {
        fun fromDomain(
            diagnosisId: String,
            rankOrder: Int,
            model: DiagnosisCandidate,
        ): DiagnosisCandidateEntity = DiagnosisCandidateEntity(
            diagnosisId = diagnosisId,
            ip = model.ip,
            eligible = model.eligible,
            success = model.success,
            total = model.total,
            successRate = model.successRate,
            averageMs = model.averageMs,
            failedPorts = model.failedPorts,
            sources = model.sources,
            sourceLabels = model.sourceLabels,
            rankOrder = rankOrder,
        )
    }
}

@Entity(
    tableName = "tasks",
    indices = [Index(value = ["created_at_ms"]), Index(value = ["status"])],
)
data class TaskEntity(
    @PrimaryKey
    val id: String,
    val type: TaskType,
    val status: TaskStatus,
    @ColumnInfo(name = "created_at_ms")
    val createdAtEpochMs: Long,
    @ColumnInfo(name = "started_at_ms")
    val startedAtEpochMs: Long?,
    @ColumnInfo(name = "finished_at_ms")
    val finishedAtEpochMs: Long?,
    @ColumnInfo(name = "input_summary")
    val inputSummary: String?,
    @ColumnInfo(name = "result_summary")
    val resultSummary: String?,
    @ColumnInfo(name = "error_code")
    val errorCode: String?,
    @ColumnInfo(name = "error_message")
    val errorMessage: String?,
    @ColumnInfo(name = "recovery_status")
    val recoveryStatus: TaskRecoveryStatus?,
) {
    fun toDomain(): TaskRecord = TaskRecord(
        id = id,
        type = type,
        status = status,
        createdAtEpochMs = createdAtEpochMs,
        startedAtEpochMs = startedAtEpochMs,
        finishedAtEpochMs = finishedAtEpochMs,
        inputSummary = inputSummary,
        resultSummary = resultSummary,
        errorCode = errorCode,
        errorMessage = errorMessage,
        recoveryStatus = recoveryStatus,
    )

    companion object {
        fun fromDomain(model: TaskRecord): TaskEntity = TaskEntity(
            id = model.id,
            type = model.type,
            status = model.status,
            createdAtEpochMs = model.createdAtEpochMs,
            startedAtEpochMs = model.startedAtEpochMs,
            finishedAtEpochMs = model.finishedAtEpochMs,
            inputSummary = model.inputSummary,
            resultSummary = model.resultSummary,
            errorCode = model.errorCode,
            errorMessage = model.errorMessage,
            recoveryStatus = model.recoveryStatus,
        )
    }
}

@Entity(
    tableName = "events",
    indices = [Index(value = ["occurred_at_ms"]), Index(value = ["retention", "occurred_at_ms"])],
)
data class EventEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val type: String,
    val severity: EventSeverity,
    val retention: EventRetention,
    val summary: String,
    @ColumnInfo(name = "details_json")
    val detailsJson: String?,
    @ColumnInfo(name = "task_id")
    val taskId: String?,
    @ColumnInfo(name = "occurred_at_ms")
    val occurredAtEpochMs: Long,
) {
    fun toDomain(): EventRecord = EventRecord(
        id = id,
        type = type,
        severity = severity,
        retention = retention,
        summary = summary,
        detailsJson = detailsJson,
        taskId = taskId,
        occurredAtEpochMs = occurredAtEpochMs,
    )

    companion object {
        fun fromDomain(model: EventRecord): EventEntity = EventEntity(
            id = model.id,
            type = model.type,
            severity = model.severity,
            retention = model.retention,
            summary = model.summary,
            detailsJson = model.detailsJson,
            taskId = model.taskId,
            occurredAtEpochMs = model.occurredAtEpochMs,
        )
    }
}
