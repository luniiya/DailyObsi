package dev.ayaya.dailyobsi.todo

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.nextcloud.android.sso.AccountImporter
import com.nextcloud.android.sso.aidl.NextcloudRequest
import com.nextcloud.android.sso.api.NextcloudAPI
import com.nextcloud.android.sso.exceptions.NextcloudHttpRequestFailedException
import com.nextcloud.android.sso.model.SingleSignOnAccount
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A failed call. [reachedServer] separates "Nextcloud said no" (show the
 *  message, keep the list live) from "couldn't get there" (fall back to the cache). */
class TodoException(message: String, val reachedServer: Boolean) : Exception(message)

/**
 * Talks to the Daily Todo app on the user's Nextcloud through Nextcloud's
 * Single Sign-On: requests are proxied by the Nextcloud Files app, which
 * holds the login and adds the auth and the `OCS-APIRequest` header itself
 * (it refuses requests that set that header). See docs/nextcloud-daily-todo.md.
 */
class NextcloudTodoClient(context: Context) {
    private val context = context.applicationContext
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val gson: Gson = GsonBuilder().create()
    private var api: NextcloudAPI? = null
    private var apiAccount: String? = null

    /** The Files-app account picked in Settings, e.g. "ayaya@nc.luniiya.me". */
    val accountName: String? get() = prefs.getString(KEY_ACCOUNT, null)

    fun connect(account: SingleSignOnAccount) {
        prefs.edit().putString(KEY_ACCOUNT, account.name).apply()
        close()
    }

    fun disconnect() {
        prefs.edit().remove(KEY_ACCOUNT).apply()
        close()
    }

    @Synchronized
    fun close() {
        runCatching { api?.close() }
        api = null
        apiAccount = null
    }

    suspend fun day(date: String): String = request("GET", "/api/day/$date").also { body ->
        serverErrorMessage(body)?.let { throw TodoException(it, reachedServer = true) }
    }

    /** [requested]'s raw JSON and parsed day. When [viewingToday], follows the
     *  board's rollover to the server's logical today (see [todoRetryDate]).
     *  Malformed JSON throws a RuntimeException. */
    suspend fun dayFollowingRollover(requested: String, viewingToday: Boolean): Pair<String, TodoDay> {
        var json = day(requested)
        var parsed = parseTodoDay(json)
        todoRetryDate(requested, parsed, viewingToday)?.let { logical ->
            json = day(logical)
            parsed = parseTodoDay(json)
        }
        return json to parsed
    }

    /** ~3 ms on the server vs ~21 ms for the whole day; poll this. */
    suspend fun dayVersion(date: String): String? = parseDayVersion(request("GET", "/api/day/$date/version"))

    suspend fun complete(id: Long, completed: Boolean) {
        checkTodoAnswer(request("PUT", "/api/items/$id/complete", mapOf("completed" to completed)))
    }

    suspend fun reorder(date: String, ids: List<Long>) {
        checkTodoAnswer(request("PUT", "/api/day/$date/order", mapOf("ids" to ids)))
    }

    /** [afterId] inserts right after that item (its sibling); [parentId] adds a subtask. Returns the new id. */
    suspend fun createQuick(date: String, title: String, parentId: Long? = null, afterId: Long? = null): Long {
        val body = buildMap<String, Any> {
            put("title", title)
            parentId?.let { put("parentId", it) }
            afterId?.let { put("afterId", it) }
        }
        val answer = request("POST", "/api/day/$date/quick", body)
        checkTodoAnswer(answer, "id")
        return createdId(answer) ?: throw TodoException("Nextcloud didn't return the new item", reachedServer = true)
    }

    suspend fun rename(id: Long, title: String) {
        checkTodoAnswer(request("PUT", "/api/items/$id", mapOf("title" to title)))
    }

    /** Deletes a quick item, or trashes a task (and its subtasks) in Tasks too. Returns the undo id. */
    suspend fun delete(id: Long): Long? = trashId(
        request("DELETE", "/api/items/$id").also { checkTodoAnswer(it, "trash") },
    )

    /** Takes one of today's items off the list for [days] days (1 = tomorrow); a task moves in
     *  Tasks too. Returns the undo id and the day it comes back. */
    suspend fun postpone(id: Long, days: Int): Pair<Long?, String?> {
        val answer = request("POST", "/api/items/$id/postpone", mapOf("days" to days))
        checkTodoAnswer(answer, "trash")
        return trashId(answer) to postponedUntil(answer)
    }

    /** Undo a delete or postpone: back where it was (or to today if its day is closed by now). */
    suspend fun restore(trash: Long) {
        checkTodoAnswer(request("POST", "/api/trash/$trash/restore", mapOf("today" to false)))
    }

    private suspend fun request(method: String, path: String, body: Any? = null): String =
        withContext(Dispatchers.IO) {
            try {
                val api = api() ?: throw TodoException("Nextcloud isn't connected", reachedServer = false)
                val request = NextcloudRequest.Builder()
                    .setMethod(method)
                    .setUrl("$BASE$path")
                    .apply { if (body != null) setRequestBody(gson.toJson(body)) }
                    .build()
                api.performNetworkRequestV2(request).body.use { it.readBytes().decodeToString() }
            } catch (error: TodoException) {
                throw error
            } catch (error: NextcloudHttpRequestFailedException) {
                // The Files app passes the response body along as the cause's message.
                val message = serverErrorMessage(error.cause?.message)
                    ?: "Nextcloud answered HTTP ${error.statusCode}"
                throw TodoException(message, reachedServer = true)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                throw TodoException(
                    error.message?.takeIf { it.isNotBlank() } ?: "Couldn't reach Nextcloud",
                    reachedServer = false,
                )
            }
        }

    @Synchronized
    private fun api(): NextcloudAPI? {
        val name = accountName ?: return null
        if (api != null && apiAccount == name) return api
        close()
        val account = runCatching { AccountImporter.getSingleSignOnAccount(context, name) }
            .getOrNull() ?: return null
        return NextcloudAPI(context, account, gson).also {
            api = it
            apiAccount = name
        }
    }

    companion object {
        /** Whether an account is picked, without building a client (the tab row needs just this). */
        fun isConnected(context: Context): Boolean =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_ACCOUNT)

        private const val PREFS = "dailyobsi_nextcloud"
        private const val KEY_ACCOUNT = "sso_account_name"
        private const val BASE = "/index.php/apps/daily_todo"
    }
}
