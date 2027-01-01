package dev.vladon.vesna.launcher.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DrawerAppOverrideDao {
    @Query("SELECT * FROM drawer_app_overrides ORDER BY userSerial, packageName, className")
    fun observeAll(): Flow<List<DrawerAppOverrideEntity>>

    @Query("SELECT * FROM drawer_app_overrides ORDER BY userSerial, packageName, className")
    suspend fun getAll(): List<DrawerAppOverrideEntity>

    @Query("SELECT * FROM drawer_app_overrides WHERE userSerial = :userSerial ORDER BY packageName, className")
    suspend fun getForUser(userSerial: Long): List<DrawerAppOverrideEntity>

    @Query("SELECT * FROM drawer_app_overrides WHERE packageName = :packageName AND className = :className AND userSerial = :userSerial")
    suspend fun get(packageName: String, className: String, userSerial: Long): DrawerAppOverrideEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: DrawerAppOverrideEntity)

    @Query("DELETE FROM drawer_app_overrides WHERE packageName = :packageName AND className = :className AND userSerial = :userSerial")
    suspend fun delete(packageName: String, className: String, userSerial: Long)

    @Query("DELETE FROM drawer_app_overrides WHERE userSerial = :userSerial")
    suspend fun deleteForUser(userSerial: Long)
}
