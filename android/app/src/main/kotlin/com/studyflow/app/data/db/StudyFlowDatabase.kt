package com.studyflow.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        QuizSessionEntity::class,
        SessionAnswerEntity::class,
        QuestionStatEntity::class,
        ReadingProgressEntity::class,
        UserSettingEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class StudyFlowDatabase : RoomDatabase() {
    abstract fun studyFlowDao(): StudyFlowDao

    companion object {
        private const val DB_NAME = "studyflow.db"

        @Volatile
        private var instance: StudyFlowDatabase? = null

        fun getInstance(context: Context): StudyFlowDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    StudyFlowDatabase::class.java,
                    DB_NAME
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }
    }
}
