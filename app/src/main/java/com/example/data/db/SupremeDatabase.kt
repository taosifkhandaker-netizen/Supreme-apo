package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        AppIdentityEntity::class,
        RawForegroundSessionEntity::class,
        RawScreenSessionEntity::class,
        HourlyAppAggregateEntity::class,
        DailyAggregateEntity::class,
        BatterySessionEntity::class,
        RawBatterySampleEntity::class,
        BatteryHealthEstimateEntity::class,
        NetworkHourlyRecordEntity::class,
        UsbDeviceEntity::class,
        UsbConnectionHistoryEntity::class,
        ExternalPowerEventEntity::class,
        MonitoringEventLogEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SupremeDatabase : RoomDatabase() {
    abstract fun appIdentityDao(): AppIdentityDao
    abstract fun foregroundSessionDao(): ForegroundSessionDao
    abstract fun screenSessionDao(): ScreenSessionDao
    abstract fun hourlyAggregateDao(): HourlyAggregateDao
    abstract fun dailyAggregateDao(): DailyAggregateDao
    abstract fun batterySessionDao(): BatterySessionDao
    abstract fun batteryHealthDao(): BatteryHealthDao
    abstract fun networkHourlyDao(): NetworkHourlyDao
    abstract fun usbAndPowerDao(): UsbAndPowerDao
    abstract fun monitoringLogDao(): MonitoringLogDao

    companion object {
        const val DATABASE_NAME = "supreme_on_intelligence.db"

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Future-proof schema migration hook
            }
        }

        @Volatile
        private var INSTANCE: SupremeDatabase? = null

        fun getInstance(context: Context): SupremeDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    SupremeDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
