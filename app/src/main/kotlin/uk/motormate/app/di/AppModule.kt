package uk.motormate.app.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import uk.motormate.app.data.MotorDatabase
import javax.inject.Singleton

/** Tells Hilt how to make things it can't construct by itself. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): MotorDatabase =
        Room.databaseBuilder(context, MotorDatabase::class.java, MotorDatabase.NAME)
            .addMigrations(*MotorDatabase.MIGRATIONS)
            .build()
}
