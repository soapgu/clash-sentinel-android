package com.soapgu.clashsentinel.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        HealthSnapshotEntity::class,
        SiteSnapshotEntity::class,
        SiteHistoryEntity::class,
        DiagnosisSnapshotEntity::class,
        DiagnosisCandidateEntity::class,
        TaskEntity::class,
        EventEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(RoomTypeConverters::class)
abstract class SentinelDatabase : RoomDatabase() {
    abstract fun healthDao(): HealthDao
    abstract fun siteDao(): SiteDao
    abstract fun diagnosisDao(): DiagnosisDao
    abstract fun taskDao(): TaskDao
    abstract fun eventDao(): EventDao

    companion object {
        const val DATABASE_NAME = "clash_sentinel.db"
    }
}
