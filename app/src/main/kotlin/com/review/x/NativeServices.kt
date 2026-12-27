package com.review.x

import android.content.*
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.media.MediaScannerConnection
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.content.FileProvider
import coil.Coil
import kotlinx.coroutines.*
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object NativeServices {
    fun open(context:Context,url:String) {
        require(safeLink(url)) { "不支持的链接" }
        val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
        try {
            tab.launchUrl(context,Uri.parse(url))
        } catch (_: ActivityNotFoundException) {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }
    fun share(context:Context,text:String,title:String="分享") {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text),title))
    }
    fun copy(context:Context,text:String) { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ReviewX",text)) }
    fun folder(settings:AppSettings,media:Media,author:String,me:String)=when(settings.reading().str(if(media.video)"videoStorageFolder" else "imageStorageFolder","default")) { "me"->me;"author"->author;else->"" }.replace(Regex("[^A-Za-z0-9_-]"),"_").take(80)
    private val mediaHttp by lazy { AppNetwork.http.newBuilder().readTimeout(2,TimeUnit.MINUTES).callTimeout(5,TimeUnit.MINUTES).build() }
    suspend fun download(context:Context,media:Media):Pair<File,String> = withContext(Dispatchers.IO) {
        val url=if(media.video) media.variants.firstOrNull()?.url ?: throw ApiFailure("视频地址不可用") else media.original
        require(safeMediaUrl(url)); val uri=url.toHttpUrl(); val format=uri.queryParameter("format")
        val ext=when { media.video->"mp4"; format=="png" || uri.encodedPath.endsWith(".png")->"png";format=="webp" || uri.encodedPath.endsWith(".webp")->"webp";else->"jpg" }
        val mime=if(media.video)"video/mp4" else if(ext=="jpg")"image/jpeg" else "image/$ext"
        val dir=File(context.cacheDir,"shared-media").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>86400000 }?.forEach { it.delete() }
        val file=File.createTempFile("Review_X_${System.currentTimeMillis()}",".$ext",dir)
        val call=mediaHttp.newCall(Request.Builder().url(url).header("User-Agent",ReaderRepository.USER_AGENT).header("Referer","https://x.com/").build())
        try {
            call.execute().use { response ->
                require(response.isSuccessful) { "媒体下载失败" }; val body=response.body ?: error("媒体为空")
                require(body.contentLength()<=512L*1024*1024) { "媒体文件超过 512 MiB" }
                body.byteStream().use { input -> file.outputStream().use { out ->
                    val buffer=ByteArray(64*1024); var total=0L
                    while(true) { currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break;total+=n;require(total<=512L*1024*1024) { "媒体文件超过 512 MiB" };out.write(buffer,0,n) }
                } }
            }
            file to mime
        } catch(error:Exception) { call.cancel();file.delete();throw error }
    }
    suspend fun save(context:Context,media:Media,folder:String) = withContext(Dispatchers.IO) {
        require(folder.matches(Regex("[A-Za-z0-9_-]{0,80}")))
        val (file,mime)=download(context,media)
        try {
            val video=media.video;val base=if(video)Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES
            val relative="$base/ReviewX"+if(folder.isBlank())"" else "/$folder"
            val name="Review_X_${System.currentTimeMillis()*1000}.${file.extension}"
            if(Build.VERSION.SDK_INT>=29) {
                val resolver=context.contentResolver
                val collection=if(video)MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val uri=resolver.insert(collection,ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,mime);put(MediaStore.MediaColumns.RELATIVE_PATH,relative);put(MediaStore.MediaColumns.IS_PENDING,1) }) ?: error("相册创建失败")
                try { resolver.openOutputStream(uri)?.use { out->file.inputStream().use { it.copyTo(out) } } ?: error("相册写入失败");check(resolver.update(uri,ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING,0) },null,null)>0) }
                catch(error:Exception) { resolver.delete(uri,null,null);throw error }
            } else {
                val directory=File(Environment.getExternalStoragePublicDirectory(base),"ReviewX"+if(folder.isBlank())"" else "/$folder")
                check(directory.exists() || directory.mkdirs());val destination=File(directory,name)
                try { file.copyTo(destination,false) } catch(error:Exception) { destination.delete();throw error }
                MediaScannerConnection.scanFile(context,arrayOf(destination.path),arrayOf(mime),null)
            }
        } finally { file.delete() }
    }
    suspend fun shareMedia(context:Context,media:Media) {
        val (file,mime)=download(context,media)
        val uri=FileProvider.getUriForFile(context,"com.review.x.compose.files",file)
        withContext(Dispatchers.Main) { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri).apply { clipData=ClipData.newRawUri("媒体",uri);addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) },"分享媒体")) }
    }
    private fun roots(context:Context)=listOf(context.cacheDir,context.codeCacheDir)+context.externalCacheDirs.filterNotNull()
    suspend fun enforceCacheLimit(context: Context, threshold: Int = AppSettings(context).int("auto_clear_cache_threshold_mb", 200)): Long =
        withContext(Dispatchers.IO) {
            if (threshold == 0 || threshold !in AppSettings.cacheThresholds) return@withContext 0L
            if (cache(context).getValue("total") < threshold * 1024L * 1024) return@withContext 0L
            clearCache(context)
        }
    fun cache(context:Context):Map<String,Long> {
        val sizes=mutableMapOf("total" to 0L,"images" to 0L,"network" to 0L,"system" to 0L)
        roots(context).forEach { root -> if(root.exists()) root.walkTopDown().onEnter { it.canonicalPath.startsWith(root.canonicalPath+File.separator)||it==root }.filter { it.isFile }.forEach { file ->
            val path=file.path.lowercase();val size=file.length();val key=when { "image" in path || file.extension.lowercase() in listOf("png","jpg","jpeg","webp","gif","mp4","m4v","mov","webm","mkv")->"images";listOf("http","webview","dio").any { it in path } || path.endsWith(".tmp")->"network";else->"system" }
            sizes["total"]=sizes.getValue("total")+size;sizes[key]=sizes.getValue(key)+size
        } };return sizes
    }
    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun clearCache(context:Context):Long=withContext(Dispatchers.IO) {
        val size=cache(context).getValue("total")
        val loader = Coil.imageLoader(context)
        val diskCache = loader.diskCache
        val imageDirectory = diskCache?.directory?.toFile()?.canonicalFile
        loader.memoryCache?.clear()
        diskCache?.clear()
        roots(context).forEach { root -> root.listFiles()?.forEach { child ->
            val canonical = child.canonicalFile
            require(canonical.path.startsWith(root.canonicalPath + File.separator))
            if (canonical != imageDirectory) check(child.deleteRecursively() || !child.exists())
        } }
        size
    }
    private val translations=android.util.LruCache<String,String>(200)
    private val translateHttp by lazy {
        AppNetwork.http.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(true)
            .build()
    }
    fun cachedTranslation(text:String):String? {
        val key = text.trim()
        return translations.get(key) ?: translations.get(text)
    }
    fun needsTranslation(text:String)=text.trim().length>=3 && !Regex("[\\u4e00-\\u9fa5]").containsMatchIn(text) && Regex("[a-zA-Z\\u3040-\\u30ff\\uac00-\\ud7af]").containsMatchIn(text)
    internal fun buildGoogleTranslateRequest(text:String,targetLang:String="zh-CN"):Request {
        val url="https://translate.googleapis.com/translate_a/single".toHttpUrl().newBuilder()
            .addQueryParameter("client","gtx")
            .addQueryParameter("sl","auto")
            .addQueryParameter("tl",targetLang)
            .addQueryParameter("dt","t")
            .build()
        return Request.Builder()
            .url(url)
            .post(FormBody.Builder(Charsets.UTF_8).add("q",text).build())
            .header("User-Agent",ReaderRepository.USER_AGENT)
            .header("Accept","application/json")
            .header("Accept-Language","zh-CN,zh;q=0.9")
            .build()
    }
    internal fun parseGoogleTranslation(raw:String):String {
        val root=runCatching { JSONArray(raw) }.getOrNull() ?: throw ApiFailure("Google 翻译返回格式异常")
        val segments=root.optJSONArray(0) ?: throw ApiFailure("Google 翻译返回为空")
        val builder=StringBuilder()
        for (i in 0 until segments.length()) {
            val segment=segments.optJSONArray(i) ?: continue
            if (segment.length()>0 && !segment.isNull(0)) builder.append(segment.optString(0))
        }
        return builder.toString().trim().also {
            if (it.isBlank()) throw ApiFailure("Google 翻译返回为空")
        }
    }
    internal fun allowedTranslateRedirect(location:String,origin:okhttp3.HttpUrl):okhttp3.HttpUrl? {
        val target=origin.resolve(location) ?: return null
        if (target.scheme!="https") return null
        return target.takeIf { it.host=="translate.googleapis.com" || it.host=="translate.google.com" }
    }
    private suspend fun executeTranslateCall(request:Request):Response = suspendCancellableCoroutine { continuation ->
        val call=translateHttp.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call:okhttp3.Call,e:IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }
            override fun onResponse(call:okhttp3.Call,response:Response) {
                if (continuation.isActive) continuation.resume(response) else response.close()
            }
        })
    }
    suspend fun translate(text:String):String {
        val key=text.trim()
        if (key.isEmpty()) throw ApiFailure("翻译内容为空")
        cachedTranslation(key)?.let { return it }
        val started=System.nanoTime()
        var request=buildGoogleTranslateRequest(key)
        var hops=0
        try {
            while (true) {
                val response=executeTranslateCall(request)
                response.use { res ->
                    if (res.code in listOf(301,302,303,307,308)) {
                        val location=res.header("Location").orEmpty()
                        if (location.contains("/sorry",ignoreCase=true)) {
                            DiagnosticLog.record("translate.google",res.code,(System.nanoTime()-started)/1_000_000)
                            throw ApiFailure("Google 翻译触发限流验证，请稍后重试")
                        }
                        val next=allowedTranslateRedirect(location,request.url)
                        if (next==null || hops>=2) {
                            DiagnosticLog.record("translate.google",res.code,(System.nanoTime()-started)/1_000_000)
                            throw ApiFailure("Google 翻译暂时不可用（${res.code}）")
                        }
                        hops++
                        request=if (res.code==307 || res.code==308) {
                            request.newBuilder().url(next).build()
                        } else {
                            Request.Builder().url(next).get()
                                .header("User-Agent",ReaderRepository.USER_AGENT)
                                .header("Accept","application/json")
                                .header("Accept-Language","zh-CN,zh;q=0.9")
                                .build()
                        }
                    } else {
                        if (res.code==429) {
                            DiagnosticLog.record("translate.google",res.code,(System.nanoTime()-started)/1_000_000)
                            throw ApiFailure("Google 翻译请求过于频繁，请稍后重试")
                        }
                        if (res.code==403) {
                            DiagnosticLog.record("translate.google",res.code,(System.nanoTime()-started)/1_000_000)
                            throw ApiFailure("Google 翻译拒绝请求（403），请检查网络环境")
                        }
                        if (!res.isSuccessful) {
                            DiagnosticLog.record("translate.google",res.code,(System.nanoTime()-started)/1_000_000)
                            throw ApiFailure("Google 翻译暂时不可用（${res.code}）")
                        }
                        val raw=withContext(Dispatchers.IO) {
                            val source=res.body?.source() ?: throw ApiFailure("Google 翻译返回为空")
                            source.request(1024*1024+1)
                            if (source.buffer.size>1024*1024) throw ApiFailure("Google 翻译响应过大")
                            source.readUtf8()
                        }
                        val translated=parseGoogleTranslation(raw)
                        translations.put(key,translated)
                        return translated
                    }
                }
            }
        } catch (cancelled:CancellationException) {
            throw cancelled
        } catch (failure:ApiFailure) {
            throw failure
        } catch (error:SocketTimeoutException) {
            DiagnosticLog.record("translate.google",duration=(System.nanoTime()-started)/1_000_000,error=error)
            throw ApiFailure("Google 翻译超时，请检查网络或代理")
        } catch (error:UnknownHostException) {
            DiagnosticLog.record("translate.google",duration=(System.nanoTime()-started)/1_000_000,error=error)
            throw ApiFailure("无法解析 Google 翻译域名，请检查网络")
        } catch (error:IOException) {
            DiagnosticLog.record("translate.google",duration=(System.nanoTime()-started)/1_000_000,error=error)
            throw ApiFailure("Google 翻译网络异常，请重试")
        } catch (error:Exception) {
            DiagnosticLog.record("translate.google",duration=(System.nanoTime()-started)/1_000_000,error=error)
            throw ApiFailure("Google 翻译失败，请稍后重试")
        }
    }
}
