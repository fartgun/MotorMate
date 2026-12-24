package uk.motormate.app
import androidx.room.*
import javax.inject.*
import androidx.compose.runtime.Composable
@Entity data class A(@PrimaryKey val id:String)
@Dao interface D { @Query("select * from A") suspend fun a():List<A> }
@Database(entities=[A::class],version=1) abstract class Db:RoomDatabase(){ abstract fun d():D }
@dagger.hilt.android.HiltAndroidApp class App:android.app.Application()
@Composable fun X(){ androidx.compose.material3.Text("x") }
