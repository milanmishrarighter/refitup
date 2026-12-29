package app.references

import android.content.Context
import android.util.Base64
import android.webkit.WebSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** A picture that can be the cover of a save. */
sealed interface Picture {
    data class Remote(val url: String) : Picture
    /** A temporary file: a snapshot of the page, or an image shared from another app. */
    data class Local(val file: File) : Picture
    /** Already in the library. */
    data class Stored(val name: String) : Picture
}

/** What the save sheet is working on. */
data class Draft(
    val url: String,
    val title: String,
    /** The page's own description, shown while saving. */
    val about: String = "",
    val note: String = "",
    val images: List<Picture> = emptyList(),
    val picked: Int = 0,
    val boards: Set<String> = emptySet(),
    /** Id of the save being changed; null for a new one. */
    val editing: String? = null,
)

object Web {
    /**
     * For sites whose scripts cancel vertical drags and leave the page stuck: a one-finger drag up or down can't be
     * cancelled while something under the finger can still scroll that way. Sideways swipes and pinches are left alone.
     */
    const val FREE_SCROLL = """(function(){
var x=0,y=0,cancel=Event.prototype.preventDefault;
addEventListener('touchstart',function(e){x=e.touches[0].clientX;y=e.touches[0].clientY},{capture:true,passive:true});
function room(n,down){
  for(;n;n=n.parentElement){
    var root=n===document.scrollingElement,o=getComputedStyle(n).overflowY;
    if(!(root?o!=='hidden':o==='auto'||o==='scroll'))continue;
    if(down?n.scrollTop>0:n.scrollTop+n.clientHeight<n.scrollHeight-1)return true;
  }
  return false;
}
Event.prototype.preventDefault=function(){
  if(this.type==='touchmove'&&this.touches&&this.touches.length===1){
    var dx=this.touches[0].clientX-x,dy=this.touches[0].clientY-y;
    if(Math.abs(dy)>Math.abs(dx)&&this.target instanceof Element&&room(this.target,dy>0))return;
  }
  return cancel.call(this);
};
})()"""

    /** Back to the top, whether the page itself scrolls or a panel inside it. Returns 1 if anything moved. */
    const val TO_TOP = """(function(){
var hit=0,seen=[];
function up(n){for(;n;n=n.parentElement){if(seen.indexOf(n)>=0)return;seen.push(n);if(n.scrollTop>40){
  n.scrollTop=Math.min(n.scrollTop,innerHeight*2);n.scrollTo({top:0,behavior:'smooth'});hit=1}}}
[.25,.5,.75].forEach(function(p){up(document.elementFromPoint(innerWidth/2,innerHeight*p))});
up(document.scrollingElement);
return hit})()"""

    /** Finds pictures on the page. `best(img)` picks a sharp version without going overboard. */
    private const val HELPERS = """
      function abs(u){try{var h=new URL(u,document.baseURI).href;return /^(https?:|data:image)/.test(h)?h:''}catch(e){return ''}}
      function bg(el){var m=/url\(["']?(.*?)["']?\)/.exec(getComputedStyle(el).backgroundImage||'');return m?abs(m[1]):''}
      function best(i){
        var set=i.getAttribute('srcset')||'',re=/(\S+)\s+([\d.]+)(w|x)/g,m,list=[];
        while(m=re.exec(set)) list.push([m[1].replace(/^,+/,''),m[3]=='x'?m[2]*500:+m[2]]);
        list.sort(function(a,b){return a[1]-b[1]});
        var fit=list.filter(function(e){return e[1]<=2048}).pop()||list[0];
        return abs(fit?fit[0]:(i.currentSrc||i.src));
      }
      function pic(el){return el.tagName=='IMG'?best(el):el.tagName=='VIDEO'?(el.poster?abs(el.poster):''):bg(el)}
    """

    /** The page you're looking at: its title and its pictures, the one filling most of the screen first. */
    const val READ_PAGE = """(function(){$HELPERS
      function meta(k){var e=document.querySelector('meta[property="'+k+'"],meta[name="'+k+'"]');return e?e.content:''}
      var found=[];
      document.querySelectorAll('img,video[poster],[style*="background-image"]').forEach(function(el){
        var r=el.getBoundingClientRect(); if(r.width<100||r.height<100) return;
        var w=Math.min(r.right,innerWidth)-Math.max(r.left,0),h=Math.min(r.bottom,innerHeight)-Math.max(r.top,0);
        if(w<=0||h<=0) return;
        var u=pic(el); if(u) found.push([u,w*h]);
      });
      found.sort(function(a,b){return b[1]-a[1]});
      var urls=found.map(function(f){return f[0]}),og=meta('og:image');
      if(og) urls.push(abs(og));
      urls=urls.filter(function(u,i){return u&&urls.indexOf(u)==i}).slice(0,10);
      return JSON.stringify({title:document.title||meta('og:title'),about:meta('og:description')||meta('description'),cover:og?abs(og):'',images:urls});
    })()"""

    /** What's under your finger, as fractions of the screen: a picture, a link, or both. */
    fun peek(fx: Float, fy: Float) = """(function(){$HELPERS
      var v=window.visualViewport||{offsetLeft:0,offsetTop:0,width:innerWidth,height:innerHeight};
      var els=document.elementsFromPoint(v.offsetLeft+$fx*v.width,v.offsetTop+$fy*v.height);
      var img='',link=null,alt='';
      els.forEach(function(el){
        if(el===document.body||el===document.documentElement) return;
        var a=el.closest('a[href]'); if(a&&!link&&/^https?:/.test(a.href)) link=a;
        if(!img){img=pic(el); if(img) alt=el.alt||''}
      });
      if(!img&&link){var i=link.querySelector('img'); if(i){img=best(i); alt=i.alt||''}}
      var text=link?(link.getAttribute('aria-label')||link.title||link.innerText||''):'';
      return JSON.stringify({image:img,link:link?link.href:'',title:alt||text});
    })()"""

    /** evaluateJavascript returns the string JSON-encoded once more. */
    fun parse(result: String?): JSONObject? = runCatching {
        JSONObject(org.json.JSONTokener(result ?: return null).nextValue() as String)
    }.getOrNull()

    private val SHORTENERS = setOf("pin.it", "bit.ly", "t.co", "adobe.ly", "goo.gl", "tinyurl.com")

    /** For links shared from other apps: the page's own title and preview picture. */
    suspend fun preview(context: Context, url: String): Draft = withContext(Dispatchers.IO) {
        if (hostOf(url).removePrefix("mobile.") in setOf("x.com", "twitter.com")) runCatching { return@withContext post(context, url) }
        runCatching {
            val c = open(context, url, null)
            try {
                val html = String(c.inputStream.use { it.readUpTo(1_500_000, strict = false) })
                val landed = c.url.toString()
                val tags = metaTags(html)
                val page = if (hostOf(url) in SHORTENERS) cleanUrl(landed) else cleanUrl(url)
                val title = tags["og:title"] ?: tags["twitter:title"]
                    ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.let(::unescape)
                    ?: ""
                val image = (tags["og:image:secure_url"] ?: tags["og:image"] ?: tags["twitter:image"])
                    ?.let { runCatching { URL(URL(landed), it).toString() }.getOrNull() }
                Draft(page, title, about = (tags["og:description"] ?: tags["description"]).orEmpty(), images = listOfNotNull(image?.let(Picture::Remote)))
            } finally { c.disconnect() }
        }.getOrElse { Draft(cleanUrl(url), "") }
    }

    /** X shows nothing to visitors, but has a public address for exactly this. */
    private fun post(context: Context, url: String): Draft {
        val c = open(context, "https://publish.twitter.com/oembed?omit_script=1&dnt=true&url=" + java.net.URLEncoder.encode(url, "UTF-8"), null)
        try {
            val o = JSONObject(String(c.inputStream.use { it.readUpTo(200_000, strict = true) }))
            val text = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(o.optString("html"))?.groupValues?.get(1).orEmpty()
            return Draft(cleanUrl(url), "${o.getString("author_name")} on X", about = unescape(text.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")).trim())
        } finally { c.disconnect() }
    }

    fun metaTags(html: String): Map<String, String> {
        val out = HashMap<String, String>()
        Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            // Quotes are optional: minified pages often drop them.
            fun attr(n: String) = Regex("(?<![\\w-])$n\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s\"'>]+))", RegexOption.IGNORE_CASE).find(m.value)
                ?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }
            val key = (attr("property") ?: attr("name"))?.lowercase() ?: return@forEach
            val value = attr("content")?.let(::unescape)?.trim().orEmpty()
            if (value.isNotEmpty()) out.putIfAbsent(key, value)
        }
        return out
    }

    private fun unescape(s: String) = s
        .replace(Regex("&#(x?)([0-9a-fA-F]+);")) { m ->
            val n = m.groupValues[2].toIntOrNull(if (m.groupValues[1].isEmpty()) 10 else 16)
            if (n != null && Character.isValidCodePoint(n)) String(Character.toChars(n)) else m.value
        }
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")

    fun download(context: Context, url: String, page: String): ByteArray {
        if (url.startsWith("data:")) return Base64.decode(url.substringAfter(";base64,", "").ifEmpty { error("unsupported data image") }, Base64.DEFAULT)
        val c = open(context, url, page)
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.use { it.readUpTo(30_000_000, strict = true) }
        } finally { c.disconnect() }
    }

    fun userAgent(context: Context): String = WebSettings.getDefaultUserAgent(context)

    private fun open(context: Context, url: String, referer: String?): HttpURLConnection {
        val c = URL(url.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", userAgent(context))
        if (!referer.isNullOrEmpty()) c.setRequestProperty("Referer", referer)
        return c
    }

    private fun InputStream.readUpTo(limit: Int, strict: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buf)
            if (n < 0) return out.toByteArray()
            out.write(buf, 0, n)
        }
        check(!strict) { "too big" }
        return out.toByteArray()
    }
}
