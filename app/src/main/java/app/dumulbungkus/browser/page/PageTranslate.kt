package app.dumulbungkus.browser.page

import android.app.Activity
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v0.36.43: penerjemah halaman browser mini, bahasa asing -> Indonesia. Tanpa pustaka tambahan dan tanpa menyuntik skrip
 * Google ke halaman (jadi tidak diblokir CSP situs): JS kecil mengumpulkan teks halaman ([COLLECT]), teksnya diterjemahkan
 * di app lewat layanan terjemahan Google tanpa kunci ([translateBatch], kumpulan kecil, dari yang terlihat dulu), lalu JS
 * menimpa isi teksnya ([apply]). Hanya teks yang dikirim, tanpa cookie atau alamat halaman. Halaman yang sudah berbahasa
 * Indonesia dikenali dari bahasa terdeteksi dan dibiarkan. [restore] mengembalikan teks asli. Keadaan hilang kalau halaman
 * berganti ([reset]). Layanannya tidak resmi: bisa membatasi atau berubah sewaktu-waktu.
 */
class PageTranslate(private val act: Activity, private val web: () -> WebView) {
    /** true selagi halaman ini sudah (atau sedang) diterjemahkan. Utas utama saja. */
    var active = false
        private set

    private var gen = 0
    private val pool = Executors.newSingleThreadExecutor()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private class Item(val idx: Int, val text: String)

    private fun toast(msg: String) = BrowserToast.makeText(act, msg, Toast.LENGTH_SHORT).show()

    /** Halaman berganti atau tab diganti: hentikan pekerjaan yang jalan dan lupakan keadaan terjemahan. */
    fun reset() {
        gen++
        active = false
    }

    fun shutdown() {
        gen++
        pool.shutdownNow()
    }

    /** Terjemahkan teks halaman yang belum diterjemahkan (panggilan kedua = konten baru saja). Utas utama. */
    fun start() {
        val w = web()
        val my = ++gen
        active = true
        toast(act.getString(R.string.br_translate_progress))
        w.evaluateJavascript(COLLECT) { raw ->
            if (my != gen || w !== web()) return@evaluateJavascript
            val items = parse(raw)
            if (items.isEmpty()) {
                active = false
                toast(act.getString(R.string.br_translate_no_text))
                return@evaluateJavascript
            }
            pool.execute { runJob(w, my, items) }
        }
    }

    /** Kembalikan teks asli halaman. Utas utama. */
    fun restore() {
        val w = web()
        gen++
        active = false
        w.evaluateJavascript(RESTORE, null)
    }

    private fun parse(raw: String?): List<Item> {
        if (raw.isNullOrEmpty() || raw == "null") return emptyList()
        return try {
            val s = JSONTokener(raw).nextValue() as? String ?: return emptyList()
            val a = JSONArray(s)
            List(a.length()) { i -> a.getJSONArray(i).let { Item(it.getInt(0), it.getString(1)) } }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Utas latar: kumpulan demi kumpulan, hasilnya langsung ditempel di halaman. */
    private fun runJob(w: WebView, my: Int, items: List<Item>) {
        val batches = ArrayList<List<Item>>()
        var cur = ArrayList<Item>()
        var chars = 0
        for (item in items) {
            if (cur.isNotEmpty() && (chars + item.text.length > MAX_CHARS || cur.size >= MAX_ITEMS)) {
                batches.add(cur)
                cur = ArrayList()
                chars = 0
            }
            cur.add(item)
            chars += item.text.length
        }
        if (cur.isNotEmpty()) batches.add(cur)

        var first = true
        for (b in batches) {
            if (my != gen) return
            val done = ArrayList<Pair<Int, String>>()
            val lang = try {
                translateBatch(b, done)
            } catch (_: Exception) {
                act.runOnUiThread {
                    if (my == gen) {
                        active = done.isNotEmpty() || !first
                        toast(act.getString(R.string.br_translate_fail))
                    }
                }
                return
            }
            if (first && lang == "id") {
                act.runOnUiThread {
                    if (my == gen) {
                        active = false
                        toast(act.getString(R.string.br_translate_already_id))
                    }
                }
                return
            }
            first = false
            val js = "window.__dbTr&&window.__dbTr.apply(" + JSONArray(done.map { JSONArray().put(it.first).put(it.second) }) + ")"
            act.runOnUiThread { if (my == gen && w === web()) w.evaluateJavascript(js, null) }
        }
        act.runOnUiThread { if (my == gen) toast(act.getString(R.string.br_translate_done)) }
    }

    /**
     * Terjemahkan [items] (satu baris per item) dalam satu permintaan, hasilnya ditambahkan ke [out]. Kalau jumlah baris hasil tidak
     * sama (Google menggabung baris), kumpulan dibelah dua dan dicoba lagi sampai satu item. Mengembalikan bahasa sumber terdeteksi.
     */
    private fun translateBatch(items: List<Item>, out: MutableList<Pair<Int, String>>): String {
        val (lang, text) = request(items.joinToString("\n") { it.text })
        val lines = text.split("\n")
        if (lines.size == items.size) {
            for (i in items.indices) out.add(items[i].idx to lines[i].trim())
        } else if (items.size == 1) {
            out.add(items[0].idx to text.replace('\n', ' ').trim())
        } else {
            val mid = items.size / 2
            translateBatch(items.subList(0, mid), out)
            translateBatch(items.subList(mid, items.size), out)
        }
        return lang
    }

    /** Satu permintaan ke layanan terjemahan. Mengembalikan (bahasa sumber terdeteksi, teks hasil). */
    private fun request(q: String): Pair<String, String> {
        val req = Request.Builder()
            .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=id&dt=t&ie=UTF-8&oe=UTF-8")
            .header("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36")
            .post(FormBody.Builder().add("q", q).build())
            .build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val root = JSONArray(r.body?.textCapped(BODY_PARSE_MAX) ?: throw java.io.IOException("kosong"))
            val seg = root.getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until seg.length()) {
                val part = seg.optJSONArray(i) ?: continue
                if (!part.isNull(0)) sb.append(part.getString(0))
            }
            return root.optString(2) to sb.toString()
        }
    }

    private companion object {
        const val MAX_CHARS = 3000
        const val MAX_ITEMS = 50

        /**
         * Kumpulkan simpul teks yang terlihat dan layak diterjemahkan (bukan skrip, gaya, kode, kolom isian, atau yang bertanda
         * translate=no); yang dekat layar didahulukan; paling banyak 80 rb karakter. Mengembalikan JSON "[[indeks,teks],...]" sebagai string.
         */
        const val COLLECT = """(function(){
var S=window.__dbTr;
if(!S){
 S=window.__dbTr={nodes:[],orig:[],done:new WeakSet()};
 S.apply=function(items){
  for(var k=0;k<items.length;k++){
   var i=items[k][0],n=S.nodes[i];
   if(!n||!n.parentNode||n.nodeValue!==S.orig[i])continue;
   var m=/^(\s*)[\s\S]*?(\s*)${'$'}/.exec(S.orig[i]);
   n.nodeValue=m[1]+items[k][1]+m[2];
   S.done.add(n);
  }
 };
 S.restore=function(){
  for(var i=0;i<S.nodes.length;i++){var n=S.nodes[i];if(n&&S.done.has(n))n.nodeValue=S.orig[i];}
  window.__dbTr=null;
 };
}
var root=document.body||document.documentElement;
if(!root)return '[]';
var w=document.createTreeWalker(root,NodeFilter.SHOW_TEXT,null);
var vh=window.innerHeight||800,near=[],far=[],total=0,n;
while((n=w.nextNode())){
 if(S.done.has(n))continue;
 var p=n.parentElement;if(!p)continue;
 var t=n.nodeValue;
 if(!/[A-Za-z\u00C0-\uFFFF]{2,}/.test(t))continue;
 if(p.closest('script,style,noscript,textarea,code,pre,svg,select,option,template,[translate=no],.notranslate,[contenteditable=true]'))continue;
 if(!p.getClientRects().length)continue;
 var r=p.getBoundingClientRect();
 var line=t.replace(/\s+/g,' ').trim();
 if(!line)continue;
 var i=S.nodes.length;S.nodes.push(n);S.orig[i]=t;
 ((r.bottom<-vh*0.5||r.top>vh*2)?far:near).push([i,line]);
}
var all=near.concat(far),out=[];
for(var j=0;j<all.length;j++){total+=all[j][1].length;if(total>80000)break;out.push(all[j]);}
return JSON.stringify(out);
})()"""

        const val RESTORE = "window.__dbTr&&window.__dbTr.restore()"
    }
}
