package app.komanoki

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import androidx.test.platform.app.InstrumentationRegistry
import app.komanoki.source.Query
import app.komanoki.source.SourceConfig
import app.komanoki.source.live.ActiveParsers
import app.komanoki.source.live.ParserUpdates
import app.komanoki.source.live.ParsersManifest
import app.komanoki.source.live.ParsersManifestException
import java.io.File
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.buffer
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class SourceUpdateTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val c = (context.applicationContext as App).container

    private fun pair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

    private fun envelope(keys: KeyPair, file: String = "a.zip"): ByteArray {
        val hash = "0".repeat(64)
        val payload = JSONObject().put("format", 1).put("api", 2).put("version", 5L).put("revision", "abc").put("minSdk", 26)
            .put("file", file).put("size", 10L).put("sha256", hash)
            .put("dex", JSONArray().put(JSONObject().put("name", "classes.dex").put("size", 10L).put("sha256", hash))).toString().toByteArray()
        val sign = Signature.getInstance("SHA256withECDSA").run { initSign(keys.private); update(payload); sign() }
        return JSONObject().put("payload", Base64.encodeToString(payload, Base64.NO_WRAP)).put("signature", Base64.encodeToString(sign, Base64.NO_WRAP)).toString().toByteArray()
    }

    @Test
    fun onlyTakesWhatTheRightKeySigned() {
        val keys = pair()
        assertEquals(5L, ParsersManifest.read(envelope(keys), listOf(keys.public)).version)
        assertThrows(ParsersManifestException::class.java) { ParsersManifest.read(envelope(keys), listOf(pair().public)) }
        val json = JSONObject(String(envelope(keys)))
        val altered = String(Base64.decode(json.getString("payload"), 0)).replace("\"version\":5", "\"version\":9")
        json.put("payload", Base64.encodeToString(altered.toByteArray(), Base64.NO_WRAP))
        assertThrows(ParsersManifestException::class.java) { ParsersManifest.read(json.toString().toByteArray(), listOf(keys.public)) }
        assertThrows(ParsersManifestException::class.java) { ParsersManifest.read(envelope(keys, "../evil.zip"), listOf(keys.public)) }
    }

    @Test
    fun readsHostNames() {
        assertEquals("example.org", SourceConfig.host(" https://Example.org/manga/1 "))
        assertEquals("a.b-c.co:8080", SourceConfig.host("a.b-c.co:8080"))
        assertNull(SourceConfig.host("not a host"))
        assertNull(SourceConfig.host("localhost"))
    }

    /** Needs a real bundle: push the two files and pass `-e bundle <folder>`. */
    @Test
    fun takesInABundleAndFallsBack() = runBlocking {
        val folder = InstrumentationRegistry.getArguments().getString("bundle")?.let(::File)
        assumeTrue("no bundle given", folder != null)
        val state = context.getSharedPreferences("test_updates", Context.MODE_PRIVATE)
        state.edit(commit = true) { clear() }
        val root = context.cacheDir.resolve("test-parsers").apply { deleteRecursively() }
        val served = OkHttpClient.Builder().addInterceptor { chain ->
            val file = File(folder, chain.request().url.pathSegments.last())
            val r = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).message("")
            if (file.exists()) r.code(200).body(file.source().buffer().asResponseBody(null, file.length())).build()
            else r.code(404).body(okio.Buffer().asResponseBody(null, 0)).build()
        }.build()
        fun updates() = ParserUpdates(state, root, CoroutineScope(Dispatchers.Default), null, { null }, { served }, "https://test.invalid")
        val u = updates()
        val before = ActiveParsers.sources.size
        try {
            assertTrue("a newer bundle is used at once", u.checkNow())
            assertFalse(ActiveParsers.isBuiltIn)
            Log.i("BUNDLE", "$before -> ${ActiveParsers.sources.size} sources, ${ActiveParsers.bundle.revision}")
            assertFalse("the same one is not fetched twice", u.checkNow())
            // A source keeps working across the change.
            val fire = c.catalogs.all.value.first { it.name.startsWith("MangaKatana") }
            val found = c.library.source(fire.id).list(Query(), 1, 0)
            Log.i("BUNDLE", "listed ${found.items.size} from ${fire.name}")
            assertTrue(found.items.isNotEmpty())
            // The next start finds it again.
            ActiveParsers.deactivate(ActiveParsers.bundle)
            updates().loadKept()
            assertFalse(ActiveParsers.isBuiltIn)
            // Given up: the app's own parsers are back and that version stays out.
            val next = updates()
            next.giveUp(ActiveParsers.bundle, IllegalStateException("test"))
            assertTrue(ActiveParsers.isBuiltIn)
            next.loadKept()
            assertTrue(ActiveParsers.isBuiltIn)
            assertTrue(runCatching { next.checkNow() }.isFailure)
        } finally {
            ActiveParsers.deactivate(ActiveParsers.bundle)
            state.edit(commit = true) { clear() }
            root.deleteRecursively()
        }
    }
}
