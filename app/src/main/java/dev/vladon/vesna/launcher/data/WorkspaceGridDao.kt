package dev.vladon.vesna.launcher.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import dev.vladon.vesna.launcher.workspace.DockPages
import kotlinx.coroutines.flow.Flow

/** The optional row stores the grid selected by the user; absence means the default. */
@Entity(tableName = "workspace_grid")
internal data class WorkspaceGridEntity(
    @PrimaryKey val id: Int = 1,
    val columnCount: Int,
    val rowCount: Int,
    @ColumnInfo(defaultValue = "0") val subgrid: Boolean = false,
    @ColumnInfo(defaultValue = "5") val dockCapacity: Int = 5,
    @ColumnInfo(defaultValue = "2") val dockPageCount: Int = DockPages.DEFAULT_PAGE_COUNT,
)

@Dao
internal interface WorkspaceGridDao {
    @Query("SELECT * FROM workspace_grid WHERE id = 1")
    suspend fun get(): WorkspaceGridEntity?

    @Query("SELECT * FROM workspace_grid WHERE id = 1")
    fun observe(): Flow<WorkspaceGridEntity?>

    @Upsert
    suspend fun set(grid: WorkspaceGridEntity)
}

@Entity(tableName = "workspace_state")
internal data class WorkspaceStateEntity(
    @PrimaryKey val id: Int = 1,
    val seeded: Boolean = false,
    val initialized: Boolean = false,
    val legacySeedPending: Boolean = false,
    @ColumnInfo(defaultValue = "0") val dockRepairPending: Boolean = false,
    @ColumnInfo(defaultValue = "1") val activePageId: Long = 1,
    @ColumnInfo(defaultValue = "1") val mainPageId: Long = 1,
)

@Dao
internal interface WorkspaceStateDao {
    @Query("SELECT * FROM workspace_state WHERE id = 1")
    suspend fun get(): WorkspaceStateEntity?

    @Upsert
    suspend fun set(state: WorkspaceStateEntity)
}
