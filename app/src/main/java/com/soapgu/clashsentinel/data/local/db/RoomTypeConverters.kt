package com.soapgu.clashsentinel.data.local.db

import androidx.room.TypeConverter
import com.soapgu.clashsentinel.domain.model.DiagnosisSkipReason
import com.soapgu.clashsentinel.domain.model.DiagnosisStatus
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.EventSeverity
import com.soapgu.clashsentinel.domain.model.HealthStatus
import com.soapgu.clashsentinel.domain.model.HealthStatusDetail
import com.soapgu.clashsentinel.domain.model.ServiceStatus
import com.soapgu.clashsentinel.domain.model.SiteErrorType
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.domain.model.TaskRecoveryStatus
import com.soapgu.clashsentinel.domain.model.TaskStatus
import com.soapgu.clashsentinel.domain.model.TaskType
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class RoomTypeConverters {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromHealthStatus(value: HealthStatus): String = value.name

    @TypeConverter
    fun toHealthStatus(value: String): HealthStatus = HealthStatus.valueOf(value)

    @TypeConverter
    fun fromHealthStatusDetail(value: HealthStatusDetail?): String? = value?.name

    @TypeConverter
    fun toHealthStatusDetail(value: String?): HealthStatusDetail? =
        value?.let { HealthStatusDetail.valueOf(it) }

    @TypeConverter
    fun fromSiteTarget(value: SiteTarget): String = value.name

    @TypeConverter
    fun toSiteTarget(value: String): SiteTarget = SiteTarget.valueOf(value)

    @TypeConverter
    fun fromSiteErrorType(value: SiteErrorType?): String? = value?.name

    @TypeConverter
    fun toSiteErrorType(value: String?): SiteErrorType? =
        value?.let { SiteErrorType.valueOf(it) }

    @TypeConverter
    fun fromServiceStatus(value: ServiceStatus?): String? = value?.name

    @TypeConverter
    fun toServiceStatus(value: String?): ServiceStatus? =
        value?.let { ServiceStatus.valueOf(it) }

    @TypeConverter
    fun fromDiagnosisStatus(value: DiagnosisStatus): String = value.name

    @TypeConverter
    fun toDiagnosisStatus(value: String): DiagnosisStatus = DiagnosisStatus.valueOf(value)

    @TypeConverter
    fun fromDiagnosisSkipReason(value: DiagnosisSkipReason?): String? = value?.name

    @TypeConverter
    fun toDiagnosisSkipReason(value: String?): DiagnosisSkipReason? =
        value?.let { DiagnosisSkipReason.valueOf(it) }

    @TypeConverter
    fun fromTaskType(value: TaskType): String = value.name

    @TypeConverter
    fun toTaskType(value: String): TaskType = TaskType.valueOf(value)

    @TypeConverter
    fun fromTaskStatus(value: TaskStatus): String = value.name

    @TypeConverter
    fun toTaskStatus(value: String): TaskStatus = TaskStatus.valueOf(value)

    @TypeConverter
    fun fromTaskRecoveryStatus(value: TaskRecoveryStatus?): String? = value?.name

    @TypeConverter
    fun toTaskRecoveryStatus(value: String?): TaskRecoveryStatus? =
        value?.let { TaskRecoveryStatus.valueOf(it) }

    @TypeConverter
    fun fromEventSeverity(value: EventSeverity): String = value.name

    @TypeConverter
    fun toEventSeverity(value: String): EventSeverity = EventSeverity.valueOf(value)

    @TypeConverter
    fun fromEventRetention(value: EventRetention): String = value.name

    @TypeConverter
    fun toEventRetention(value: String): EventRetention = EventRetention.valueOf(value)

    @TypeConverter
    fun fromIntList(value: List<Int>): String = json.encodeToString(value)

    @TypeConverter
    fun toIntList(value: String): List<Int> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)

    @TypeConverter
    fun fromStringList(value: List<String>): String = json.encodeToString(value)

    @TypeConverter
    fun toStringList(value: String): List<String> =
        if (value.isBlank()) emptyList() else json.decodeFromString(value)
}
