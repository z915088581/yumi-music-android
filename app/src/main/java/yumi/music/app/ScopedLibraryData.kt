package yumi.music.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import yumi.music.store.LibraryScope
import yumi.music.store.PlaylistStore
import yumi.music.store.TrashStore

/** Read and apply library snapshots for one verified local account. Does not write to the cloud. */
internal object ScopedLibraryData {
    fun read(context: Context, owner: String): JSONObject {
        fun pref(name: String, fallback: String = "") =
            LibraryScope.open(context, name, owner).getString("list", fallback) ?: fallback

        val playlists = PlaylistStore(context, owner)
        val data = LibraryScope.open(context, "yumi_playlists", owner)
        val songs = JSONObject()
        val covers = JSONObject()
        for (name in playlists.names()) {
            val raw = data.getString("songs_$name", "").orEmpty()
            if (raw.isNotEmpty()) runCatching { songs.put(name, JSONArray(raw)) }
            val cover = playlists.coverOf(name)
            if (!cover.isNullOrEmpty()) covers.put(name, cover)
        }
        return JSONObject()
            .put("fav", pref("yumi_favs"))
            .put("recent", pref("yumi_recent"))
            .put("favDeleted", pref("yumi_fav_deleted", "[]"))
            .put("playlists", playlists.namesString())
            .put("plDeleted", playlists.deletedString())
            .put("plDeletedAt", playlists.deletedAtJson())
            .put("plAddedAt", playlists.addedAtJson())
            .put("plSongsDeleted", playlists.songsDeletedJson())
            .put("plData", songs.toString())
            .put("plCovers", covers.toString())
            .put("trash", TrashStore(context, owner).exportJson())
            .put("social", yumi.music.MiyoSocialStore.exportSnapshot(context, owner).toString())
    }

    fun apply(context: Context, owner: String, snapshot: JSONObject) {
        for ((name, key) in listOf("yumi_favs" to "fav", "yumi_fav_deleted" to "favDeleted", "yumi_recent" to "recent")) {
            if (snapshot.has(key)) LibraryScope.open(context, name, owner).edit()
                .putString("list", snapshot.optString(key)).apply()
        }
        val playlists = PlaylistStore(context, owner)
        playlists.setDeletedString(snapshot.optString("plDeleted", playlists.deletedString()))
        if (snapshot.has("plDeletedAt")) playlists.setDeletedAtJson(snapshot.optString("plDeletedAt"))
        if (snapshot.has("plAddedAt")) playlists.setAddedAtJson(snapshot.optString("plAddedAt"))
        if (snapshot.has("plSongsDeleted")) playlists.setSongsDeletedJson(snapshot.optString("plSongsDeleted"))
        if (snapshot.has("trash")) TrashStore(context, owner).importJson(snapshot.optString("trash"))
        if (snapshot.has("social")) {
            val social = runCatching { JSONObject(snapshot.optString("social", "")) }.getOrNull()
            if (social != null) yumi.music.MiyoSocialStore.importSnapshot(context, owner, social)
        }
        val gone = playlists.deleted().toSet()
        val names = snapshot.optString("playlists").split('\u0001')
            .filter { it.isNotBlank() && it !in gone }.distinct()
        val songs = runCatching { JSONObject(snapshot.optString("plData")) }.getOrElse { JSONObject() }
        val covers = runCatching { JSONObject(snapshot.optString("plCovers")) }.getOrElse { JSONObject() }
        val prefs = LibraryScope.open(context, "yumi_playlists", owner)
        val ed = prefs.edit().putString("names", names.joinToString("\u0001"))
        for (name in gone) {
            ed.remove("songs_$name").remove("cover_$name")
        }
        for (name in names) {
            songs.optJSONArray(name)?.let { ed.putString("songs_$name", it.toString()) }
            if (covers.has(name)) ed.putString("cover_$name", covers.optString(name))
        }
        ed.apply()
    }
}
