package dev.tobins.mealplanner.app.tracking

import dev.tobins.mealplanner.api.DiaryWeek
import dev.tobins.mealplanner.app.ApiClient
import io.ktor.client.call.body
import io.ktor.client.request.get

/** The week that holds [date], Monday to Sunday, with what each day added up to (issue 477). */
suspend fun ApiClient.diaryWeek(date: String): DiaryWeek = http.get("api/diary/week/$date").body()
