package com.soapgu.clashsentinel.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.soapgu.clashsentinel.domain.model.EventRetention
import com.soapgu.clashsentinel.domain.model.SiteTarget
import com.soapgu.clashsentinel.domain.model.TaskStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface HealthDao {
    @Query("SELECT * FROM health_snapshot WHERE id = 1")
    fun observeSnapshot(): Flow<HealthSnapshotEntity?>

    @Query("SELECT * FROM health_snapshot WHERE id = 1")
    suspend fun getSnapshot(): HealthSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(snapshot: HealthSnapshotEntity)
}

@Dao
interface SiteDao {
    @Query("SELECT * FROM site_snapshots")
    fun observeSnapshots(): Flow<List<SiteSnapshotEntity>>

    @Query("SELECT * FROM site_snapshots")
    suspend fun getSnapshots(): List<SiteSnapshotEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshots(items: List<SiteSnapshotEntity>)

    @Insert
    suspend fun insertHistory(items: List<SiteHistoryEntity>)

    @Query(
        """
        DELETE FROM site_history
        WHERE target = :target AND id NOT IN (
            SELECT id FROM site_history
            WHERE target = :target
            ORDER BY checked_at_ms DESC, id DESC
            LIMIT :keepLimit
        )
        """,
    )
    suspend fun pruneHistoryForTarget(target: SiteTarget, keepLimit: Int)

    @Transaction
    suspend fun recordSiteResults(
        snapshots: List<SiteSnapshotEntity>,
        history: List<SiteHistoryEntity>,
        keepPerTarget: Int = 200,
    ) {
        upsertSnapshots(snapshots)
        insertHistory(history)
        snapshots.map { it.target }.distinct().forEach { target ->
            pruneHistoryForTarget(target, keepPerTarget)
        }
    }
}

@Dao
interface DiagnosisDao {
    @Query("SELECT * FROM diagnosis_snapshots ORDER BY saved_at_ms DESC LIMIT 1")
    fun observeLatestSnapshot(): Flow<DiagnosisSnapshotEntity?>

    @Query("SELECT * FROM diagnosis_snapshots ORDER BY saved_at_ms DESC LIMIT 1")
    suspend fun getLatestSnapshot(): DiagnosisSnapshotEntity?

    @Query("SELECT * FROM diagnosis_candidates WHERE diagnosis_id = :diagnosisId ORDER BY rank_order ASC")
    fun observeCandidates(diagnosisId: String): Flow<List<DiagnosisCandidateEntity>>

    @Query("SELECT * FROM diagnosis_candidates WHERE diagnosis_id = :diagnosisId ORDER BY rank_order ASC")
    suspend fun getCandidates(diagnosisId: String): List<DiagnosisCandidateEntity>

    @Query("DELETE FROM diagnosis_snapshots")
    suspend fun clearAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSnapshot(snapshot: DiagnosisSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCandidates(candidates: List<DiagnosisCandidateEntity>)

    @Transaction
    suspend fun replaceLatest(
        snapshot: DiagnosisSnapshotEntity,
        candidates: List<DiagnosisCandidateEntity>,
    ) {
        clearAll()
        insertSnapshot(snapshot)
        if (candidates.isNotEmpty()) {
            insertCandidates(candidates)
        }
    }
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks WHERE id = :id")
    fun observeById(id: String): Flow<TaskEntity?>

    @Query("SELECT * FROM tasks ORDER BY created_at_ms DESC LIMIT :limit")
    fun observeRecent(limit: Int = 20): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE status IN ('QUEUED', 'RUNNING')")
    suspend fun getActiveTasks(): List<TaskEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: TaskEntity)

    @Query(
        """
        UPDATE tasks
        SET status = :interruptedStatus,
            finished_at_ms = :finishedAtEpochMs,
            error_code = 'APP_RESTART_INTERRUPTED',
            error_message = :message
        WHERE status IN ('QUEUED', 'RUNNING')
        """,
    )
    suspend fun interruptActiveTasks(
        finishedAtEpochMs: Long,
        message: String,
        interruptedStatus: TaskStatus = TaskStatus.INTERRUPTED,
    ): Int
}

@Dao
interface EventDao {
    @Query("SELECT * FROM events ORDER BY occurred_at_ms DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int = 100): Flow<List<EventEntity>>

    @Insert
    suspend fun insert(event: EventEntity): Long

    @Query(
        """
        DELETE FROM events
        WHERE retention = :retention AND id NOT IN (
            SELECT id FROM events
            WHERE retention = :retention
            ORDER BY occurred_at_ms DESC, id DESC
            LIMIT :keepLimit
        )
        """,
    )
    suspend fun pruneByRetention(retention: EventRetention, keepLimit: Int)

    @Transaction
    suspend fun appendAndPrune(
        event: EventEntity,
        ordinaryKeepLimit: Int = 300,
        criticalKeepLimit: Int = 200,
    ): Long {
        val insertedId = insert(event)
        val limit = when (event.retention) {
            EventRetention.ORDINARY -> ordinaryKeepLimit
            EventRetention.CRITICAL -> criticalKeepLimit
        }
        pruneByRetention(event.retention, limit)
        return insertedId
    }
}
