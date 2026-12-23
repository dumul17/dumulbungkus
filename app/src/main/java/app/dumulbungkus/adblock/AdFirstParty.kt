package app.dumulbungkus.adblock

/**
 * v0.36.535 (first-party batch 1), MODE BAYANGAN: sinyal path/label iklan pada permintaan satu situs, plus konteks slot DOM-nya.
 * Hanya dicetak di Diagnosa; tidak dipanggil [BlockPolicy]. Pencocok hanya ada di Kotlin (tanpa cermin JS); JS cuma membaca DOM.
 */
internal object AdFirstParty {
    private val SEGMENTS = setOf("ads", "adserver", "banner", "banners", "sponsored", "promo")
    private val LABELS = setOf("ads", "adserver", "track", "pixel")

    /** `path:ads`, `label:track`, atau keduanya; kosong kalau tidak ada. Segmen harus utuh (berkas terakhir dinilai tanpa ekstensi). */
    fun signal(url: String): String {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return ""
        val rest = url.substringAfter("://").substringBefore('#').substringBefore('?')
        val labels = rest.substringBefore('/').substringBefore(':').lowercase().split('.')
        val parts = rest.substringAfter('/', "").lowercase().split('/')
        val seg = parts.indices.firstNotNullOfOrNull { i ->
            val p = if (i == parts.lastIndex) parts[i].substringBefore('.') else parts[i]
            p.takeIf { it in SEGMENTS }
        }
        val label = labels.first().takeIf { labels.size >= 3 && it in LABELS }
        return listOfNotNull(seg?.let { "path:$it" }, label?.let { "label:$it" }).joinToString(" ")
    }

    /** Skrip baca saja: satu baris konteks per alamat di [urls], urutan sama. Hanya dokumen utama. */
    fun slotJs(urls: List<String>): String = SLOT_JS.replace("__URLS__", urls.joinToString(",", "[", "]") { quote(it) })

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            if (c == '"' || c == '\\') append('\\').append(c)
            else if (c < ' ' || c == '\u2028' || c == '\u2029') append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else append(c)
        }
        append('"')
    }

    private const val SLOT_JS = """
(function (urls) {
  var els = document.querySelectorAll('img,iframe,script,video,source,embed');
  function bare(u) { return String(u || '').split('#')[0].split('?')[0]; }
  function labeled(e) {
    for (var n = e, i = 0; n && i < 3; n = n.parentElement, i++) {
      var s = n.previousElementSibling, k = [s].concat([].slice.call(n.children, 0, 6));
      for (var j = 0; j < k.length; j++) {
        var t = k[j] && (k[j].textContent || '').trim();
        if (t && t.length < 16 && /^(iklan|ads?|advertisement|sponsored|bersponsor)$/i.test(t)) return true;
      }
    }
    return false;
  }
  return urls.map(function (u) {
    for (var i = 0; i < els.length; i++) {
      var e = els[i];
      if (bare(e.currentSrc || e.src) !== u) continue;
      var r = e.getBoundingClientRect(), a = e.closest('a[href]');
      var link = !a ? '-' : a.hostname === location.hostname ? 'host-sama' : 'host-lain';
      return e.tagName.toLowerCase() + ' ' + Math.round(r.width) + 'x' + Math.round(r.height) + ' tautan=' + link + ' label=' + (labeled(e) ? 'ya' : '-');
    }
    return 'tanpa elemen';
  }).join('\n');
})(__URLS__)
"""
}
