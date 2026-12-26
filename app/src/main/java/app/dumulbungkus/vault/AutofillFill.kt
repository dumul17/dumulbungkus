package app.dumulbungkus.vault

/**
 * v0.36.405 (password manager, batch 6 autofill ketuk): logika murni isian form — kecocokan origin persis, escaper literal
 * JS, skrip probe (tanpa rahasia) dan skrip isi, parser kode hasil. Tanpa Android; pemilih/unlock native ada di
 * `browser.shell.AutofillPrompt`, dimulai hanya dari ketukan user di menu native. Tidak ada isi otomatis saat halaman
 * dimuat dan tidak ada auto-submit dalam bentuk apa pun.
 *
 * Dua fase probe→isi: probe menentukan bentuk form ([AutofillMode]) tanpa membawa rahasia apa pun; skrip isi hanya
 * membawa nilai yang memang diisikan (layar username-saja tidak membawa password, layar password-saja tidak membawa
 * username). Nilai masuk skrip hanya sebagai literal hasil [escapeJsString] — tidak pernah interpolasi mentah dan tidak
 * pernah `.replace` placeholder (password yang mengandung teks placeholder tidak bisa memecah skrip).
 *
 * Pernyataan pertama kedua skrip adalah cek `location.origin` persis lawan origin yang dipilih user di native, menutup
 * balapan navigasi di belakang dialog. Sesudah terisi, password hidup di DOM halaman asal (sifat autofill di mana pun);
 * yang dijaga di sini: tidak pernah ke origin lain, tidak ke iframe/shadow DOM (versi pertama), tidak ke field
 * `new-password`/`one-time-code`/readonly/tak terlihat.
 */
enum class AutofillMode(val code: String) {
    USER_ONLY("user"),
    PASS_ONLY("pass"),
    BOTH("both"),
    AMBIGUOUS("ambig"),
    NONE("none"),
    ORIGIN_MISMATCH("origin"),
    FAILED("fail"),
    OK("ok");

    companion object {
        fun of(code: String): AutofillMode? = entries.firstOrNull { it.code == code }
    }
}

object AutofillFill {
    /** Entri yang boleh mengisi [origin] kanonik: kesetaraan string persis saja. Subdomain/www/port beda = tidak cocok; `origin=null` tidak pernah ikut. */
    fun matching(entries: List<VaultEntry>, origin: String): List<VaultEntry> =
        entries.filter { it.origin == origin }

    /**
     * Literal string JS ASCII murni untuk [value], termasuk kutipnya. Semua non-ASCII jadi `\uXXXX` per unit UTF-16
     * (emoji = dua escape surrogate, surrogate lepas dipertahankan apa adanya), kontrol jadi escape pendek/`\u00XX`,
     * U+2028/U+2029 ikut ter-escape. Sengaja bukan `JSONObject.quote`: itu stub JVM di unit test, escaping-nya hijau palsu.
     */
    fun escapeJsString(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (c in value) {
            when (c) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                else -> if (c.code in 0x20..0x7E && c != '<' && c != '>' && c != '&') {
                    out.append(c)
                } else {
                    out.append("\\u")
                    out.append(c.code.toString(16).padStart(4, '0'))
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    /** Skrip probe: tanpa rahasia, mengembalikan kode [AutofillMode] bentuk form saat ini. */
    fun probeScript(origin: String): String =
        "(function(){if(location.origin!==${escapeJsString(origin)})return \"origin\";$FIELD_JS" +
            "var f=findFields();return f.mode;})()"

    /**
     * Skrip isi untuk [mode] hasil probe. [username]/[password] hanya yang relevan mode itu yang masuk skrip; mode lain
     * (ambig/none/origin/fail) tidak menghasilkan skrip isi sama sekali (null).
     */
    fun fillScript(origin: String, mode: AutofillMode, username: String, password: String): String? {
        val userLit = if (mode == AutofillMode.USER_ONLY || mode == AutofillMode.BOTH) escapeJsString(username) else "null"
        val passLit = if (mode == AutofillMode.PASS_ONLY || mode == AutofillMode.BOTH) escapeJsString(password) else "null"
        if (mode != AutofillMode.USER_ONLY && mode != AutofillMode.PASS_ONLY && mode != AutofillMode.BOTH) return null
        return "(function(){if(location.origin!==${escapeJsString(origin)})return \"origin\";$FIELD_JS" +
            "return fillFields($userLit,$passLit);})()"
    }

    /**
     * Kode hasil dari `evaluateJavascript`: WebView mengembalikan hasil string sebagai JSON (`"\"ok\""`), null sebagai
     * `null`. Apa pun yang bukan kode dikenal = null (gagal bersih, bukan tebakan).
     */
    fun parseResult(raw: String?): AutofillMode? {
        val t = raw?.trim() ?: return null
        val code = when {
            t.length >= 2 && t.first() == '"' && t.last() == '"' -> t.substring(1, t.length - 1)
            else -> t
        }
        return AutofillMode.of(code)
    }

    /**
     * Pencari field bersama probe+isi. Token autocomplete dipecah spasi (`section-blue username` sah). Field tak
     * terlihat/readonly/disabled dilewati (honeypot). Username wajib satu form dengan password, atau tanpa form di
     * kontainer bersama terdekat dan bukan milik form lain; field cari/newsletter/kupon ditolak. Layar username-saja
     * wajib bukti username/login, bukan teks/email tunggal sembarang. Dua password tanpa tepat satu
     * `current-password` = ambigu; `new-password` saja dan `one-time-code` tidak pernah diisi. Username terisi beda ditimpa pasangan; sama persis
     * hanya password yang diisi. Setter asli prototipe + event input/change supaya SPA sadar; fokus tidak disentuh;
     * tidak ada submit/klik/Enter sintetis dan tidak ada listener yang tinggal di halaman.
     */
    private val FIELD_JS = """
function tokens(el){return (el.getAttribute('autocomplete')||'').toLowerCase().split(/\s+/);}
function hasTok(el,t){var a=tokens(el);for(var i=0;i<a.length;i++)if(a[i]===t)return true;return false;}
function visible(el){if(!el||el.disabled||el.readOnly||el.type==='hidden')return false;var r=el.getBoundingClientRect();if(r.width<2||r.height<2)return false;for(var n=el;n&&n.tagName!=='BODY';n=n.parentElement){var st=window.getComputedStyle(n);if(n===el&&(st.visibility==='hidden'||n.getAttribute('aria-hidden')==='true'))return false;if(st.display==='none'||st.opacity==='0')return false;}return true;}
function inputs(){var list=document.querySelectorAll('input'),out=[];for(var i=0;i<list.length;i++)if(visible(list[i]))out.push(list[i]);return out;}
function attr(el,n){return (el.getAttribute&&el.getAttribute(n))||'';}
function meta(el){return (attr(el,'name')+' '+attr(el,'id')+' '+attr(el,'autocomplete')+' '+attr(el,'placeholder')+' '+attr(el,'aria-label')+' '+attr(el,'title')+' '+attr(el,'class')).replace(/([a-z])([A-Z])/g,'$1 $2').toLowerCase().replace(/[_-]+/g,' ');}
function badUser(el){return (el.type||'').toLowerCase()==='search'||attr(el,'name')==='q'||/(^|[^a-z])(search|cari|telusuri|newsletter|subscribe|subscription|coupon|kupon|promo|voucher|discount|diskon)([^a-z]|$)/.test(meta(el));}
function userScore(el){var t=(el.type||'text').toLowerCase();if(badUser(el)||(t!=='text'&&t!=='email'&&t!=='tel')||hasTok(el,'one-time-code')||hasTok(el,'new-password'))return -1;if(hasTok(el,'username'))return 100;if(/(^|[^a-z])(username|user name|userid|user id|login|akun|pengguna)([^a-z]|$)/.test(meta(el)))return 90;if(hasTok(el,'email')||t==='email')return 80;if(/(^|[^a-z])(user|account)([^a-z]|$)/.test(meta(el)))return 75;if(/(^|[^a-z])(e mail|email)([^a-z]|$)/.test(meta(el)))return 70;if(!/(^|[^a-z])(otp|kode|code|verification|verifikasi|pin)([^a-z]|$)/.test(meta(el))&&(t==='tel'||/(^|[^a-z])(phone|mobile|msisdn|hp|ponsel|telepon|whatsapp|identifier|nik|nim|nis|npm)([^a-z]|$)/.test(meta(el))))return 70;return 10;}
function formOf(el){return el.form||(el.closest?el.closest('form'):null);}
function actionOk(el){var f=formOf(el);if(!f)return true;var raws=[f.getAttribute('action')],subs=document.querySelectorAll('button,input'),i,t,fa;for(i=0;i<subs.length;i++){if(subs[i].form!==f)continue;t=(subs[i].getAttribute('type')||'').toLowerCase();if(t==='submit'||t==='image'||(subs[i].tagName==='BUTTON'&&t!=='button'&&t!=='reset')){fa=subs[i].getAttribute('formaction');if(fa!==null)raws.push(fa);}}for(i=0;i<raws.length;i++){if(raws[i]===null||raws[i]==='')continue;try{if(new URL(raws[i],document.baseURI).origin!==location.origin)return false;}catch(e){return false;}}return true;}
function commonDepth(a,b){var seen=[],n=b,i;while(n){seen.push(n);n=n.parentElement;}n=a;var d=0;while(n){i=seen.indexOf(n);if(i>=0)return d+i;n=n.parentElement;d++;}return 999;}
function loginContext(el){var roots=[],f=formOf(el),n=el.parentElement,i;if(f)roots=[f];else while(n&&n.tagName!=='BODY'&&roots.length<4){roots.push(n);n=n.parentElement;}for(i=0;i<roots.length;i++){var r=roots[i],text=(attr(r,'id')+' '+attr(r,'class')+' '+attr(r,'action')+' '+attr(r,'aria-label')).toLowerCase();var els=r.querySelectorAll?r.querySelectorAll('button,h1,h2,h3,legend,label'):[];for(var j=0;j<els.length;j++)text+=' '+((els[j].innerText||els[j].textContent||'')+'').toLowerCase();var ins=r.querySelectorAll?r.querySelectorAll('input'):[];for(var k=0;k<ins.length;k++)if((ins[k].type||'').toLowerCase()==='submit')text+=' '+((ins[k].value||'')+'').toLowerCase();text=text.replace(/[_-]+/g,' ');if(/login|log in|sign ?in|(^|[^a-z])masuk([^a-z]|$)/.test(text))return true;if(/newsletter|subscri|langganan|coupon|kupon|promo|voucher|search|(^|[^a-z])cari([^a-z]|$)/.test(text))return false;if(/(^|[^a-z])(account|akun|auth|continue|lanjut|lanjutkan|selanjutnya|next|berikutnya)([^a-z]|$)/.test(text))return true;}return false;}
function pickUser(all,pw){var pwForm=formOf(pw),cands=[],loose=[],i,el,score,bar;for(i=0;i<all.length;i++){el=all[i];if(el===pw)continue;score=userScore(el);if(score<0)continue;if(pwForm){if(formOf(el)!==pwForm){if(!formOf(el)&&score>=90)loose.push({el:el,score:score,idx:i,depth:0});continue;}}else if(formOf(el))continue;else if(score<70&&el.closest){bar=el.closest('header,nav,[role="search"],[role="banner"]');if(bar&&!bar.contains(pw))continue;}cands.push({el:el,score:score,idx:i,depth:pwForm?0:commonDepth(el,pw)});}if(pwForm&&!cands.length)cands=loose;if(!pwForm&&cands.length){var min=999;for(i=0;i<cands.length;i++)if(cands[i].depth<min)min=cands[i].depth;cands=cands.filter(function(c){return c.depth<=min+1;});}var best=null,bestScore=-1,pwIdx=all.indexOf(pw);for(i=0;i<cands.length;i++){var c=cands[i],before=c.idx<pwIdx;if(!before&&c.score<70)continue;var s=c.score+(before?20:0)-Math.min(Math.abs(c.idx-pwIdx),10);if(s>bestScore){bestScore=s;best=c.el;}}return best;}
function pickUserOnly(all){var best=null,bestScore=-1;for(var i=0;i<all.length;i++){var el=all[i],score=userScore(el);if(score<70)continue;if(score<90&&!loginContext(el))continue;if(score>bestScore){bestScore=score;best=el;}}return best;}
function findFields(){
  var all=inputs(),pws=[],cur=[],i,el;
  for(i=0;i<all.length;i++){el=all[i];if((el.type||'').toLowerCase()==='password'&&!hasTok(el,'one-time-code')){pws.push(el);if(hasTok(el,'current-password'))cur.push(el);}}
  var pw=null;
  if(cur.length===1)pw=cur[0];
  else if(pws.length===1&&!hasTok(pws[0],'new-password'))pw=pws[0];
  else if(pws.length>0)return{mode:'ambig',user:null,pw:null};
  if(pw&&!actionOk(pw))return{mode:'none',user:null,pw:null};
  var user=pw?pickUser(all,pw):pickUserOnly(all);
  if(!pw&&user&&!actionOk(user))return{mode:'none',user:null,pw:null};
  var mode=pw&&user?'both':pw?'pass':user?'user':'none';
  return{mode:mode,user:user,pw:pw};
}
function setVal(el,val){
  var d=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value');
  if(d&&d.set)d.set.call(el,val);else el.value=val;
  try{el.dispatchEvent(new InputEvent('input',{bubbles:true}));}catch(e){el.dispatchEvent(new Event('input',{bubbles:true}));}
  el.dispatchEvent(new Event('change',{bubbles:true}));
  return el.value===val;
}
function fillFields(userVal,passVal){
  var f=findFields();
  if(f.mode==='ambig')return 'ambig';
  if(f.mode==='none')return 'none';
  var ok=true;
  if(userVal!==null&&f.user&&(f.mode==='user'||f.user.value!==userVal))ok=setVal(f.user,userVal)&&ok;
  if(passVal!==null&&f.pw)ok=setVal(f.pw,passVal)&&ok;
  if(userVal!==null&&!f.user&&f.mode!=='pass')return 'fail';
  if(passVal!==null&&!f.pw)return 'fail';
  return ok?'ok':'fail';
}
""".trimIndent().replace("\n", "")
}
