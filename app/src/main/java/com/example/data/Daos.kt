package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ContainerDao {
    @Query("SELECT * FROM containers ORDER BY lastLaunchedAt DESC, createdAt DESC")
    fun observeAll(): Flow<List<ContainerEntity>>

    @Query("SELECT * FROM containers WHERE id = :id")
    fun observeById(id: Long): Flow<ContainerEntity?>

    @Query("SELECT * FROM containers WHERE id = :id")
    suspend fun getById(id: Long): ContainerEntity?

    @Query("SELECT COUNT(*) FROM containers")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(container: ContainerEntity): Long

    @Update
    suspend fun update(container: ContainerEntity)

    @Delete
    suspend fun delete(container: ContainerEntity)

    @Query("UPDATE containers SET lastLaunchedAt = :timestamp WHERE id = :id")
    suspend fun updateLastLaunched(id: Long, timestamp: Long)
}

@Dao
interface WindowsAppDao {
    @Query("SELECT * FROM windows_apps ORDER BY lastRunAt DESC, addedAt DESC")
    fun observeAll(): Flow<List<WindowsAppEntity>>

    @Query("SELECT * FROM windows_apps WHERE containerId = :containerId ORDER BY lastRunAt DESC, addedAt DESC")
    fun observeByContainer(containerId: Long): Flow<List<WindowsAppEntity>>

    @Query("SELECT * FROM windows_apps WHERE id = :id")
    suspend fun getById(id: Long): WindowsAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(app: WindowsAppEntity): Long

    @Update
    suspend fun update(app: WindowsAppEntity)

    @Delete
    suspend fun delete(app: WindowsAppEntity)

    @Query("UPDATE windows_apps SET lastRunAt = :timestamp WHERE id = :id")
    suspend fun updateLastRun(id: Long, timestamp: Long)
}

@Dao
interface InputProfileDao {
    @Query("SELECT * FROM input_profiles ORDER BY id ASC")
    fun observeAll(): Flow<List<InputProfileEntity>>

    @Query("SELECT * FROM input_profiles WHERE id = :id")
    suspend fun getById(id: Long): InputProfileEntity?

    @Query("SELECT COUNT(*) FROM input_profiles")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: InputProfileEntity): Long

    @Update
    suspend fun update(profile: InputProfileEntity)

    @Delete
    suspend fun delete(profile: InputProfileEntity)
}
