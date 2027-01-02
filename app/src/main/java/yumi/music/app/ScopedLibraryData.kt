package yumi.music.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import yumi.music.model.Song
import yumi.music.model.SongKey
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
            // 必须放 JSONArray 而不是 JSON 字符串：否则 plData 会把数组二次编码成字符串，
            // 合并时读不到曲目，云端旧快照或 60 首旧列表会把刚导入的整张歌单覆盖回去。
            if (raw.isNotEmpty()) runCatching { songs.put(name, JSONArray(compactSongs(raw))) }
            val cover = playlists.coverOf(name)
            if (!cover.isNullOrEmpty()) covers.put(name, cover)
        }
        val acct = context.getSharedPreferences("yumi_acct_$owner", Context.MODE_PRIVATE)
        val session = context.getSharedPreferences("yumi_account", Context.MODE_PRIVATE)
        val nick = session.getString("nick_$owner", "").orEmpty()
            .ifBlank { acct.getString("nick", "").orEmpty() }
        val avatar = session.getString("avatar_$owner", "").orEmpty()
            .ifBlank { acct.getString("avatar", "").orEmpty() }
        return JSONObject()
            // 云快照只带用户真正看得到的收藏/最近播放；旧版本可能把同一首歌的多个音源重复写进本地，
            // 原样上传会把快照撑得很大（MIYO 备份图上限 1.2M 字符，超了会被截断导致同步回退到旧快照）。
            .put("fav", compactSongs(pref("yumi_favs")))
            .put("recent", compactSongs(pref("yumi_recent")))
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
            .put("nick", nick)
            .put("avatar", avatar)
            .put("phone", acct.getString("phone", "").orEmpty())
            .put("bio", acct.getString("bio", "").orEmpty())
            .put("region", acct.getString("region", "").orEmpty())
            .put("prefs", acct.getString("prefs", "").orEmpty())
            .put("profileUpdated", acct.getLong("profile_updated", 0L))
            .put("profileTimes", acct.getString("profile_times", "").orEmpty())
    }

    /** 按与界面一致的跨源身份去重 JSON 歌曲数组，保留原始对象字段（at/addedAt 等）。 */
    private fun compactSongs(raw: String): String {
        if (raw.isBlank()) return raw
        return runCatching {
            val arr = JSONArray(raw)
            val out = JSONArray()
            val kept = ArrayList<Song>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val s = Song()
                s.id = o.optLong("id", 0)
                s.source = o.optString("source", "netease")
                s.sid = o.optString("sid", "")
                s.name = o.optString("name", "")
                s.artist = o.optString("artist", "")
                s.localPath = o.optString("path", o.optString("local", ""))
                if (kept.any { SongKey.same(it, s) }) continue
                kept.add(s)
                out.put(o)
            }
            out.toString()
        }.getOrDefault(raw)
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

        // 账号资料与头像一起写入本地账号桶，另一端修改后拉取即可立即刷新「我的」页。
        if (snapshot.has("nick") || snapshot.has("avatar") || snapshot.has("phone")
            || snapshot.has("bio") || snapshot.has("region") || snapshot.has("prefs")
            || snapshot.has("profileUpdated") || snapshot.has("profileTimes")
        ) {
            val nick = snapshot.optString("nick", "")
            val avatar = snapshot.optString("avatar", "")
            val phone = snapshot.optString("phone", "")
            val bio = snapshot.optString("bio", "")
            val region = snapshot.optString("region", "")
            val prefsValue = snapshot.optString("prefs", "")
            val ts = snapshot.optLong("profileUpdated", 0L)
            val acctEditor = context.getSharedPreferences("yumi_acct_$owner", Context.MODE_PRIVATE).edit()
            if (snapshot.has("nick")) acctEditor.putString("nick", nick)
            if (snapshot.has("avatar")) acctEditor.putString("avatar", avatar)
            if (snapshot.has("phone")) acctEditor.putString("phone", phone)
            if (snapshot.has("bio")) acctEditor.putString("bio", bio)
            if (snapshot.has("region")) acctEditor.putString("region", region)
            if (snapshot.has("prefs")) acctEditor.putString("prefs", prefsValue)
            if (ts > 0L) acctEditor.putLong("profile_updated", ts)
            if (snapshot.has("profileTimes")) acctEditor.putString("profile_times", snapshot.optString("profileTimes", ""))
            acctEditor.apply()

            val sessionEditor = context.getSharedPreferences("yumi_account", Context.MODE_PRIVATE).edit()
            if (snapshot.has("nick")) {
                sessionEditor.putString("nick", nick)
                sessionEditor.putString("nick_$owner", nick)
            }
            if (snapshot.has("avatar")) sessionEditor.putString("avatar_$owner", avatar)
            if (ts > 0L) sessionEditor.putLong("profile_updated_$owner", ts)
            sessionEditor.apply()
        }
    }
}
