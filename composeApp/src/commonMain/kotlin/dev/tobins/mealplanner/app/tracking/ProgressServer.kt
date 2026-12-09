package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryWeek
import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.profile
import dev.tobins.mealplanner.app.saveProfile

/** The two calls on the weight log that the import of Health Connect's weighings makes as well as the progress screen. */
internal interface WeightsServer {
    suspend fun weights(): WeightLog

    /** Sets the weighing of [date], a new one or over the one of that day. */
    suspend fun setWeight(date: String, kg: Double): WeightLog
}

/**
 * What the progress screen asks of the server, so that [ProgressState] is tested with a server that answers what a test
 * says. Like the [ApiClient] calls they stand for, they throw when the call fails; the state turns that into what the
 * screen shows.
 */
internal interface ProgressServer : WeightsServer {
    /** The week that holds [date], with what each of its days added up to. */
    suspend fun diaryWeek(date: String): DiaryWeek

    suspend fun deleteWeight(date: String): WeightLog

    suspend fun profile(): ProfileState

    suspend fun saveProfile(profile: Profile): ProfileState
}

/** The progress screen's server: the calls of `TrackingCalls.kt` and `SharedApiCalls.kt` on this client. */
internal fun ApiClient.progressServer(): ProgressServer {
    val api = this
    return object : ProgressServer {
        override suspend fun weights() = api.weights()
        override suspend fun diaryWeek(date: String) = api.diaryWeek(date)
        override suspend fun setWeight(date: String, kg: Double) = api.setWeight(date, kg)
        override suspend fun deleteWeight(date: String) = api.deleteWeight(date)
        override suspend fun profile() = api.profile()
        override suspend fun saveProfile(profile: Profile) = api.saveProfile(profile)
    }
}
