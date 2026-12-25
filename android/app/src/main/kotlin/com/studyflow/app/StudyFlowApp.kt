package com.studyflow.app

import android.app.Application
import android.content.Context
import com.studyflow.app.data.db.StudyFlowDao
import com.studyflow.app.data.db.StudyFlowDatabase
import com.studyflow.app.data.prefs.SettingsStore
import com.studyflow.app.data.prefs.TokenVault
import com.studyflow.app.data.repo.CourseRepository
import com.studyflow.app.data.repo.QuizRepository
import com.studyflow.app.data.repo.StatsRepository
import com.studyflow.app.data.sync.OkHttpCourseSyncClient

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: StudyFlowDatabase = StudyFlowDatabase.getInstance(appContext)
    val dao: StudyFlowDao = database.studyFlowDao()
    val tokenVault: TokenVault = TokenVault(appContext)
    val settingsStore: SettingsStore = SettingsStore(appContext, tokenVault)
    val courseRepository: CourseRepository = CourseRepository(appContext, dao, settingsStore)
    val quizRepository: QuizRepository = QuizRepository(database, dao, settingsStore)
    val statsRepository: StatsRepository = StatsRepository(dao)
    val syncClient: OkHttpCourseSyncClient = OkHttpCourseSyncClient(
        context = appContext,
        courseRepository = courseRepository,
        settingsStore = settingsStore,
        tokenVault = tokenVault
    )
}

class StudyFlowApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
