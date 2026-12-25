/*
 * FinTrack
 * Copyright (C) 2026 Bhuvan (app.upstream242@passmail.com)
 * SPDX-License-Identifier: GPL-3.0-or-later

 This program is free software: you can redistribute it and/or modify
 it under the terms of the GNU General Public License as published by
 the Free Software Foundation, either version 3 of the License, or
 (at your option) any later version.

 This program is distributed in the hope that it will be useful,
 but WITHOUT ANY WARRANTY; without even the implied warranty of
 MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 GNU General Public License for more details.
 */

package com.openapps.fintrack.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.openapps.fintrack.R
import com.openapps.fintrack.domain.repository.FinanceRepository
import io.ktor.http.*
import io.ktor.network.tls.certificates.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.auth.*
import io.ktor.server.auth.jwt.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import com.openapps.fintrack.cert.x509.X509SelfSignedGenerator
import java.io.FileOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.NetworkInterface
import java.time.LocalDate
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate

@Serializable
data class TransactionDto(
    val id: Int = 0, val date: String, val time: String, val accountId: Int,
    val toAccountId: Int? = null, val categoryId: Int?, val amount: Double,
    val note: String?, val tags: String? = null, val transactionNumber: String? = null,
    val partyId: Int? = null, val toPartyId: Int? = null,
    val subName: String? = null, val subFrequency: Int? = null, val subFrequencyUnit: String? = null,
    val subEffectiveFrom: String? = null,
    val categoryName: String? = null, val categoryType: String? = null, 
    val accountName: String? = null, val toAccountName: String? = null,
    val partyName: String? = null, val toPartyName: String? = null,
    val isReconciled: Boolean = false
)

@Serializable
data class CategoryDto(val id: Int, val name: String, val type: String)

@Serializable
data class MajorHeadDto(val id: Int, val name: String)

@Serializable
data class MinorHeadDto(val id: Int, val name: String, val majorHeadId: Int)

@Serializable
data class AccountDto(val id: Int, val name: String, val type: String, val balance: Double, val majorHeadId: Int? = null, val minorHeadId: Int? = null, val openingBalance: Double = 0.0)

@Serializable
data class TagDto(val id: Int, val name: String, val isEnabled: Boolean)

@Serializable
data class TemplateDto(
    val id: Int, val name: String, val type: String, val accountId: Int?,
    val toAccountId: Int?, val categoryId: Int?, val amount: Double?,
    val note: String?, val tags: String?
)

@Serializable
data class ClientConnection(val ip: String, val lastSeen: Long, val userAgent: String, val sessionId: String = "")

@Serializable
data class NoteDto(val id: Int = 0, val title: String, val content: String, val type: String = "text", val notebookId: Int? = null, val createdAt: Long, val tags: String? = null, val editedAt: Long? = null)

@Serializable
data class NotebookDto(val id: Int, val name: String, val createdAt: Long)

@Serializable
data class PairingNewResponse(val id: String, val code: String, val fingerprint: String? = null)

@Serializable
data class PairingStatusResponse(
    val authorized: Boolean,
    val token: String? = null,
    val echo_id: String? = null,
    val error: String? = null
)

data class TerminationLog(val timestamp: Long, val client: String, val reason: String)

data class PairingRequest(val id: String, val ip: String, val userAgent: String, val code: String, val certFingerprint: String? = null)

private class PairingSession(
    val id: String,
    val code: String,
    val ip: String,
    val userAgent: String,
    val createdAt: Long,
    @Volatile var authorized: Boolean = false,
    
    @Volatile var allowWrite: Boolean = false
)

private class WebSession(val ip: String, val userAgent: String, val createdAt: Long, val canWrite: Boolean = false) {

    @Volatile var lastActive: Long = createdAt
}

private val secureRandom = SecureRandom()

private fun randomToken(bytes: Int = 32): String {
    val b = ByteArray(bytes)
    secureRandom.nextBytes(b)
    return b.joinToString("") { "%02x".format(it) }
}

class ServerManager(private val context: Context, private val repository: FinanceRepository) {

    private val _isRunning = MutableStateFlow(false)
    val isRunning = _isRunning.asStateFlow()

    private val _isStopping = MutableStateFlow(false)
    val isStopping = _isStopping.asStateFlow()

    private val _httpUrl = MutableStateFlow<String?>(null)
    val httpUrl = _httpUrl.asStateFlow()

    private val _httpsUrl = MutableStateFlow<String?>(null)
    val httpsUrl = _httpsUrl.asStateFlow()
    
    private val _serverError = MutableStateFlow<String?>(null)
    val serverError = _serverError.asStateFlow()

    private val _activeClients = MutableStateFlow<Map<String, ClientConnection>>(emptyMap())
    val activeClients = _activeClients.asStateFlow()

    private val _certFingerprint = MutableStateFlow<String?>(null)
    
    val certFingerprint = _certFingerprint.asStateFlow()

    private val _terminationLogs = MutableStateFlow<List<TerminationLog>>(emptyList())
    val terminationLogs = _terminationLogs.asStateFlow()

    private var server: EmbeddedServer<NettyApplicationEngine, NettyApplicationEngine.Configuration>? = null
    private var serverJob: Job? = null
    private val serverScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val dbWriteMutex = Mutex()

    @Volatile private var jwtSecret: String = randomToken()
    private val jwtIssuer = "fintrack-server"
    private val jwtAudience = "fintrack-client"
    private val jwtRealm = "fintrack"

    private val SESSION_TTL_MS = 4L * 60 * 60 * 1000       
    private val PAIRING_TTL_MS = 2L * 60 * 1000            
    private val SESSION_IDLE_MS = 30L * 60 * 1000          
    private val MAX_PENDING_PAIRINGS = 10
    private val MAX_PENDING_PER_IP = 2                     
    private val MAX_REQUESTS_PER_MINUTE = 300              
    private val requestWindows = ConcurrentHashMap<String, LongArray>()   
    private val MAX_BODY_BYTES = 1L * 1024 * 1024          

    private val pendingPairings = ConcurrentHashMap<String, PairingSession>()
    private val pairingRateLimit = ConcurrentHashMap<String, Long>()
    
    private val validSessions = ConcurrentHashMap<String, WebSession>()

    var onDatabaseChange: (() -> Unit)? = null

    private val NOTIFICATION_ID = 888

    fun startServerInternal(httpPort: Int = 8080, httpsPort: Int = 8443) {
        if (_isRunning.value) return
        _serverError.value = null
        if (!EncryptedPrefsHelper.isAvailable) {
            _serverError.value = "Secure storage unavailable; server not started"
            return
        }
        if (!hasLocalNetworkPermission(context)) {

            _serverError.value = "Local network permission is required so other devices can reach the web server. " +
                "Grant \"Nearby devices / Local network\" access to FinTrack in system settings and try again."
            addLog("Error", "Local network permission not granted; server not started")
            stopServer()
            return
        }

        val lanIp = getLocalIpAddress()
        if (lanIp == null) {
            _serverError.value = "No Wi-Fi/LAN address found. Connect to a Wi-Fi network (or enable the hotspot) and try again."
            addLog("Error", "No LAN IP found; server not started")
            stopServer()
            return
        }
        val ip: String = lanIp
        _httpUrl.value = "http://$ip:$httpPort"
        _httpsUrl.value = "https://$ip:$httpsPort"
        Log.d("ServerManager", "Starting server on ${_httpUrl.value} and ${_httpsUrl.value}")
        addLog("Server", "Starting on http://$ip:$httpPort & https://$ip:$httpsPort...")

        val keyStore = loadOrCreateKeyStore(ip)
        if (keyStore == null) {
            
            _serverError.value = "Could not create the TLS certificate; server not started"
            addLog("Error", "TLS certificate unavailable; server not started")
            stopServer()
            return
        }
        
        jwtSecret = randomToken()
        validSessions.clear()
        pendingPairings.clear()
        _activeClients.value = emptyMap()

        serverJob = serverScope.launch {
            while (isActive) {
                delay(60000) 
                val now = System.currentTimeMillis()
                prunePairings(now)
                val currentClients = _activeClients.value
                val pruned = currentClients.filter { now - it.value.lastSeen < 300000 }
                if (pruned.size != currentClients.size) {
                    _activeClients.value = pruned
                }
            }
        }

        try {
            val env = applicationEnvironment {}
            server = embeddedServer(Netty, environment = env, configure = {
                runningLimit = 32
                tcpKeepAlive = true

                enableHttp2 = false
                
                connector {
                    host = ip
                    port = httpPort
                }
                sslConnector(
                    keyStore = keyStore,
                    keyAlias = "fintrack",
                    keyStorePassword = { tlsPassword.toCharArray() },
                    privateKeyPassword = { tlsPassword.toCharArray() }
                ) {
                    host = ip
                    port = httpsPort
                }
            }) {
                install(ContentNegotiation) {
                    json(
                        kotlinx.serialization.json.Json {
                            prettyPrint = false
                            isLenient = true
                            ignoreUnknownKeys = true
                        }
                    )
                }
                
                intercept(ApplicationCallPipeline.Plugins) {
                    val local = call.request.local
                
                    if (!this@ServerManager.isPrivateClient(local.remoteAddress)) {
                        this@ServerManager.addLog("Guard", "Blocked non-LAN client ${local.remoteAddress}")
                        call.respond(HttpStatusCode.Forbidden)
                        finish()
                        return@intercept
                    }
                
                    val hostHeader = (call.request.headers["Host"] ?: call.request.headers[":authority"])
                        ?.substringBefore(':')?.lowercase()
                    if (hostHeader == null || (hostHeader != local.localAddress.lowercase() && hostHeader != "localhost")) {
                        this@ServerManager.addLog("Guard", "Rejected Host header '$hostHeader' from ${local.remoteAddress}")
                        call.respond(HttpStatusCode(421, "Misdirected Request"), "Use the address shown in the FinTrack app.")
                        finish()
                        return@intercept
                    }
                
                    run {
                        val nowMs = System.currentTimeMillis()
                        val w = this@ServerManager.requestWindows.compute(local.remoteAddress) { _, cur ->
                            if (cur == null || nowMs - cur[0] >= 60_000L) longArrayOf(nowMs, 1L)
                            else { cur[1]++; cur }
                        }!!
                        if (w[1] > this@ServerManager.MAX_REQUESTS_PER_MINUTE) {
                            call.response.header("Retry-After", "60")
                            call.respond(HttpStatusCode.TooManyRequests, "Rate limit exceeded")
                            finish()
                            return@intercept
                        }
                    }
                
                    val r = call.response
                    r.header("Content-Security-Policy",
                        "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; " +
                        "img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'self'; " +
                        "frame-ancestors 'none'; object-src 'none'")
                    r.header("X-Content-Type-Options", "nosniff")
                    r.header("X-Frame-Options", "DENY")
                    r.header("Referrer-Policy", "no-referrer")
                    r.header("Cache-Control", "no-store")
                    
                    if (local.localPort == httpPort) {
                        this@ServerManager.addLog("Web", "Redirecting ${local.remoteAddress} from HTTP to HTTPS")
                        call.respondRedirect("https://${local.localAddress}:$httpsPort${call.request.uri}", permanent = false)
                        finish()
                        return@intercept
                    }
                    
                    val m = call.request.httpMethod
                    if (m == HttpMethod.Post || m == HttpMethod.Put || m == HttpMethod.Patch) {
                        val len = call.request.contentLength()
                        if (len == null) { call.respond(HttpStatusCode.LengthRequired); finish(); return@intercept }
                        if (len > this@ServerManager.MAX_BODY_BYTES) { call.respond(HttpStatusCode.PayloadTooLarge); finish(); return@intercept }
                    }
                }
                install(Authentication) {
                    jwt("auth-jwt") {
                        realm = jwtRealm
                        verifier(
                            JWT.require(Algorithm.HMAC256(jwtSecret))
                                .withAudience(jwtAudience)
                                .withIssuer(jwtIssuer)
                                .build()
                        )
                        validate { credential ->
                            
                            val jti = credential.payload.id
                            val session = if (jti != null) validSessions[jti] else null
                            val nowMs = System.currentTimeMillis()
                            if (session != null && jti != null && nowMs - session.lastActive >= SESSION_IDLE_MS) {
                            
                                disconnectClient(jti)
                                null
                            } else if (session != null &&
                                credential.payload.audience.contains(jwtAudience) &&
                                nowMs - session.createdAt < SESSION_TTL_MS
                            ) {
                                session.lastActive = nowMs
                                JWTPrincipal(credential.payload)
                            } else null
                        }
                    }
                }

                routing {
                    get("/") {
                        this@ServerManager.addLog("Web", "Client loaded index.html (${call.request.local.remoteAddress})")
                        call.respondText(this@ServerManager.getWebClientHtml(), ContentType.Text.Html)
                    }

                    get("/app.js") {
                        call.respondText(this@ServerManager.getWebClientJs(), ContentType.Application.JavaScript)
                    }
                    get("/index.html") {
                        this@ServerManager.addLog("Web", "Client loaded index.html (${call.request.local.remoteAddress})")
                        call.respondText(this@ServerManager.getWebClientHtml(), ContentType.Text.Html)
                    }

                    get("/pairing/new") {
                        val sm = this@ServerManager
                        val remoteIp = call.request.local.remoteAddress
                        val now = System.currentTimeMillis()
                        sm.prunePairings(now)
                        val last = sm.pairingRateLimit[remoteIp] ?: 0L
                        if (now - last < 10000) {
                            call.respond(HttpStatusCode.TooManyRequests, "Rate limit exceeded")
                            return@get
                        }
                        if (sm.pendingPairings.size >= sm.MAX_PENDING_PAIRINGS) {
                            call.respond(HttpStatusCode.ServiceUnavailable, "Too many pairing requests")
                            return@get
                        }
                        if (sm.pendingPairings.values.count { it.ip == remoteIp } >= sm.MAX_PENDING_PER_IP) {
                            call.respond(HttpStatusCode.TooManyRequests, "Too many pending pairings from this address")
                            return@get
                        }
                        sm.pairingRateLimit[remoteIp] = now

                        val pairingId = UUID.randomUUID().toString()
                        val code = String.format(Locale.US, "%06d", secureRandom.nextInt(1_000_000))
                        val ua = (call.request.headers["User-Agent"] ?: "Browser")
                            .filter { it.code in 32..126 }.take(120)
                        sm.pendingPairings[pairingId] = PairingSession(pairingId, code, remoteIp, ua, now)
                        sm.addLog("Pairing", "Pairing requested from $remoteIp")
                        call.respond(PairingNewResponse(pairingId, code, sm._certFingerprint.value))
                    }

                    get("/pairing/qr/{id}") {
                        val sm = this@ServerManager
                        val id = call.parameters["id"].orEmpty().trim().lowercase()
                        val s = sm.pendingPairings[id]
                        
                        if (s != null && !sm.isExpired(s) && !s.authorized && s.ip == call.request.local.remoteAddress) {
                            val stream = ByteArrayOutputStream()
                            sm.generateQrBitmap(id).compress(Bitmap.CompressFormat.PNG, 100, stream)
                            call.respondBytes(stream.toByteArray(), ContentType.Image.PNG)
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }

                    get("/pairing/status/{id}") {
                        val sm = this@ServerManager
                        val id = call.parameters["id"].orEmpty().trim().lowercase()
                        val s = sm.pendingPairings[id]
                        if (s == null || s.ip != call.request.local.remoteAddress) {
                            call.respond(HttpStatusCode.NotFound)
                            return@get
                        }
                        if (sm.isExpired(s)) {
                            sm.pendingPairings.remove(id, s)
                            call.respond(HttpStatusCode.NotFound)
                            return@get
                        }
                        if (!s.authorized) {
                            call.respond(PairingStatusResponse(authorized = false))
                            return@get
                        }
                        
                        if (sm.pendingPairings.remove(id, s)) {
                            val token = sm.issueToken(WebSession(s.ip, s.userAgent, System.currentTimeMillis(), s.allowWrite))
                            sm.addLog("Auth", "Pairing successful for ${s.ip}")
                            call.respond(PairingStatusResponse(authorized = true, token = token))
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }

                    get("/{path...}") {
                        val path = call.parameters["path"] ?: ""
                        if (!path.startsWith("api") && !path.startsWith("pairing")) {
                            this@ServerManager.addLog("Web", "Client loaded index.html (fallback for /$path)")
                            call.respondText(this@ServerManager.getWebClientHtml(), ContentType.Text.Html)
                        } else {
                            call.respond(HttpStatusCode.NotFound)
                        }
                    }

                    authenticate("auth-jwt") {
                        intercept(ApplicationCallPipeline.Call) {
                            val sm = this@ServerManager
                            val jti = call.principal<JWTPrincipal>()?.payload?.id
                            val session = if (jti != null) sm.validSessions[jti] else null
                            if (jti != null && session != null) {

                                val reqIp = call.request.local.remoteAddress
                                val reqUa = (call.request.headers["User-Agent"] ?: "Browser")
                                    .filter { it.code in 32..126 }.take(120)
                                if (reqIp != session.ip || reqUa != session.userAgent) {
                                    sm.addLog("Guard", "Session bound to ${session.ip} used from $reqIp; revoked")
                                    sm.disconnectClient(jti)
                                    call.respond(HttpStatusCode.Unauthorized)
                                    finish()
                                    return@intercept
                                }
                                
                                val m = call.request.httpMethod
                                val isWrite = m == HttpMethod.Post || m == HttpMethod.Put || m == HttpMethod.Patch || m == HttpMethod.Delete
                                if (isWrite && !session.canWrite && call.request.local.uri != "/api/logout") {
                                    call.respond(HttpStatusCode.Forbidden, "This session is read-only. Re-pair and allow changes on the phone.")
                                    finish()
                                    return@intercept
                                }
                                sm._activeClients.update {
                                    it + (jti to ClientConnection(session.ip, System.currentTimeMillis(), session.userAgent, jti))
                                }
                            }
                        }
                        route("/api") {
                            
                            post("/logout") {
                                val jti = call.principal<JWTPrincipal>()?.payload?.id
                                if (jti != null) this@ServerManager.disconnectClient(jti)
                                call.respond(HttpStatusCode.NoContent)
                            }
                            get("/accounts") {
                                try {
                                    val dateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                                    val data = this@ServerManager.repository.getAccountBalances(dateStr).first()
                                    val minorHeads = this@ServerManager.repository.getAllMinorHeads().first()
                                    val accountsRaw = this@ServerManager.repository.getAllAccounts().first()
                                    
                                    call.respond(data.map { acc ->
                                        val minor = minorHeads.find { it.id == acc.minorHeadId }
                                        val majorId = minor?.majorHeadId
                                        val accountRaw = accountsRaw.find { it.id == acc.id }
                                        AccountDto(acc.id, acc.name, acc.type, acc.balance.toDouble() / 100.0, majorId, acc.minorHeadId, accountRaw?.openingBalance ?: 0.0)
                                    })
                                } catch (e: Exception) {
                                    Log.e("ServerManager", "Error fetching accounts", e)
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }

                            get("/major_heads") {
                                try {
                                    val data = this@ServerManager.repository.getAllMajorHeads().first()
                                    call.respond(data.map { MajorHeadDto(it.id, it.name) })
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }

                            get("/minor_heads") {
                                try {
                                    val data = this@ServerManager.repository.getAllMinorHeads().first()
                                    call.respond(data.map { MinorHeadDto(it.id, it.name, it.majorHeadId) })
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }

                            get("/categories") {
                                try {
                                    val categories = this@ServerManager.repository.getAllCategories().first()
                                    call.respond(categories.map { CategoryDto(it.id, it.name, it.type) })
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }

                            get("/tags") {
                                try {
                                    val tags = this@ServerManager.repository.getAllTags().first()
                                    call.respond(tags.map { TagDto(it.id, it.name, it.isEnabled) })
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }

                            get("/subscription_statuses") {
                                try {
                                    val data = this@ServerManager.repository.getAllSubscriptionStatuses().first()
                                    call.respond(data)
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }
                            
                            get("/parties") {
                                try {
                                    val parties = this@ServerManager.repository.getAllParties().first()
                                    call.respond(parties.map { TagDto(it.id, it.name, it.isEnabled) })
                                } catch (e: Exception) {
                                    call.respond(HttpStatusCode.InternalServerError, "DB Error")
                                }
                            }
                            
                            get("/transactions") {
                                val transactions = this@ServerManager.repository.getAllTransactionsWithDetails().first()
                                call.respond(transactions.map { this@ServerManager.toDto(it) })
                            }

                            get("/notes") {
                                val notes = this@ServerManager.repository.getAllNotes().first()
                                call.respond(notes.map { NoteDto(it.id, it.title, it.content, it.type, it.notebookId, it.createdAt, it.tags, it.editedAt) })
                            }

                            get("/notebooks") {
                                val notebooks = this@ServerManager.repository.getAllNotebooks().first()
                                call.respond(notebooks.map { NotebookDto(it.id, it.name, it.createdAt) })
                            }

                            post("/notebooks") {
                                val sm = this@ServerManager
                                try {
                                    val dto = call.receive<NotebookDto>()
                                    val name = dto.name.trim()
                                    if (name.isEmpty() || name.length > 100) {
                                        call.respond(HttpStatusCode.BadRequest, "Invalid notebook name")
                                        return@post
                                    }
                                    
                                    sm.repository.upsertNotebook(Notebook(0, name, System.currentTimeMillis()))
                                    call.respond(HttpStatusCode.Created, "Saved")
                                } catch (e: Exception) {
                                    sm.respondSaveError(call, e)
                                }
                            }

                            post("/notes") {
                                val sm = this@ServerManager
                                try {
                                    val dto = call.receive<NoteDto>()
                                    if (dto.title.length > 500 || dto.content.length > 200_000 ||
                                        (dto.type != "text" && dto.type != "checklist") || (dto.tags?.length ?: 0) > 500
                                    ) {
                                        call.respond(HttpStatusCode.BadRequest, "Invalid note")
                                        return@post
                                    }
                                    if (dto.notebookId != null &&
                                        sm.repository.getAllNotebooks().first().none { it.id == dto.notebookId }
                                    ) {
                                        call.respond(HttpStatusCode.BadRequest, "Unknown notebook")
                                        return@post
                                    }
                                    val now = System.currentTimeMillis()
                                    
                                    val existing = if (dto.id != 0) sm.repository.getAllNotes().first().find { it.id == dto.id } else null
                                    if (dto.id != 0 && existing == null) {
                                        call.respond(HttpStatusCode.NotFound, "Note not found")
                                        return@post
                                    }
                                    sm.repository.upsertNote(Note(
                                        id = existing?.id ?: 0,
                                        title = dto.title,
                                        content = dto.content,
                                        type = dto.type,
                                        notebookId = dto.notebookId,
                                        createdAt = existing?.createdAt ?: now,
                                        tags = dto.tags,
                                        editedAt = now,
                                        isDeleted = false
                                    ))
                                    call.respond(HttpStatusCode.Created, "Saved")
                                } catch (e: Exception) {
                                    sm.respondSaveError(call, e)
                                }
                            }

                            delete("/notes/{id}") {
                                val id = call.parameters["id"]?.toIntOrNull()
                                if (id != null) {
                                    val notes = this@ServerManager.repository.getAllNotes().first()
                                    val note = notes.find { it.id == id }
                                    if (note != null) {
                                        this@ServerManager.repository.deleteNote(note)
                                        call.respond(HttpStatusCode.OK)
                                    } else {
                                        call.respond(HttpStatusCode.NotFound)
                                    }
                                } else {
                                    call.respond(HttpStatusCode.BadRequest)
                                }
                            }
                            
                            post("/transactions") {
                                try {
                                    val dto = call.receive<TransactionDto>()
                                    val invalid = this@ServerManager.validateTransaction(dto)
                                    if (invalid != null) {
                                        call.respond(HttpStatusCode.BadRequest, invalid)
                                        return@post
                                    }
                                    
                                    val type = when {
                                        dto.toAccountId != null -> "transfer"
                                        dto.categoryId != null -> {
                                            val cat = this@ServerManager.repository.getAllCategories().first().find { it.id == dto.categoryId }
                                            cat?.type ?: "expense"
                                        }
                                        else -> "expense"
                                    }

                                    val prefix = when (type) {
                                        "income" -> "INC"
                                        "expense" -> "EXP"
                                        "transfer" -> "TNF"
                                        else -> "TXN"
                                    }

                                    this@ServerManager.dbWriteMutex.withLock {
                                        val lastNum = this@ServerManager.repository.getLastTransactionHeaderNumber(prefix) ?: this@ServerManager.repository.getLastTransactionNumber(prefix)
                                        val nextSerial = if (lastNum != null) {
                                            val parts = lastNum.split("/")
                                            val lastSerial = parts.last().toIntOrNull() ?: 99999
                                            lastSerial + 1
                                        } else {
                                            100000
                                        }
                                        
                                        val year = try { LocalDate.parse(dto.date).year } catch(e: Exception) { LocalDate.now().year }
                                        val txnNumber = "$prefix/$year/$nextSerial"

                                        val header = TransactionHeader(
                                            id = 0, 
                                            transactionNumber = txnNumber,
                                            date = dto.date,
                                            time = dto.time,
                                            note = dto.note,
                                            partyId = dto.partyId,
                                            toPartyId = dto.toPartyId,
                                            subName = dto.subName,
                                            subFrequency = dto.subFrequency,
                                            subFrequencyUnit = dto.subFrequencyUnit,
                                            subEffectiveFrom = dto.subEffectiveFrom?.takeIf { dto.subName != null && it.isNotBlank() && it != dto.date },
                                            editedAt = System.currentTimeMillis()
                                        )
                                        val headerId = this@ServerManager.repository.insertTransactionHeader(header).toInt()

                                        val amountMinorUnits = kotlin.math.round(dto.amount * 100.0).toLong()
                                        val line = TransactionLine(
                                            headerId = headerId,
                                            accountId = dto.accountId,
                                            toAccountId = dto.toAccountId,
                                            categoryId = if (dto.toAccountId != null) null else dto.categoryId,
                                            amount = dto.amount,
                                            amountMinorUnits = amountMinorUnits,
                                            amountOriginal = dto.amount,
                                            amountOriginalMinorUnits = amountMinorUnits,
                                            currencyCode = "INR",
                                            amountBase = dto.amount,
                                            amountBaseMinorUnits = amountMinorUnits
                                        )
                                        this@ServerManager.repository.insertTransactionLines(listOf(line))

                                        try {
                                            this@ServerManager.repository.insertTransactionLegacy(this@ServerManager.toEntity(dto).copy(id = 0, transactionNumber = txnNumber, isReconciled = false))
                                        } catch(e: Exception) {
                                            Log.e("ServerManager", "Legacy insert fallback error", e)
                                        }
                                    }
                                    
                                    withContext(Dispatchers.Main) {
                                        this@ServerManager.onDatabaseChange?.invoke()
                                    }
                                    
                                    call.respond(HttpStatusCode.Created, "Saved")
                                } catch (e: Exception) {
                                    this@ServerManager.respondSaveError(call, e)
                                }
                            }
                        }
                    }
                }
            }

            serverScope.launch {
                try {
                    server?.start(wait = false)
                    addLog("Server", "Server online at https://$ip:$httpsPort (http://$ip:$httpPort redirects to HTTPS)")
                    _certFingerprint.value?.let { addLog("TLS", "Certificate SHA-256: $it") }
                    addLog("Diag", "Android API ${Build.VERSION.SDK_INT}, localNet perm=${hasLocalNetworkPermission(context)}")
                    for (port in listOf(httpPort, httpsPort)) {
                        for (host in listOf(ip)) {
                            val ok = try {
                                java.net.Socket().use { it.connect(java.net.InetSocketAddress(host, port), 2000) }
                                "OK"
                            } catch (e: Exception) { "FAILED (${e.javaClass.simpleName}: ${e.message})" }
                            addLog("Diag", "Self-connect $host:$port -> $ok")
                        }
                    }
                } catch (e: Exception) {
                    Log.e("ServerManager", "Server failed to start", e)
                    addLog("Error", "Start failed: ${e.localizedMessage}")
                    withContext(Dispatchers.Main) {
                        _isRunning.value = false
                        _serverError.value = "Start failed: ${e.localizedMessage}"
                        stopServer()
                    }
                }
            }
            _isRunning.value = true
        } catch (e: Exception) {
            addLog("Error", "Init failed: ${e.localizedMessage}")
            _serverError.value = "Init failed: ${e.localizedMessage}"
            _isRunning.value = false
        }
    }

    fun startServer(httpPort: Int = 8080, httpsPort: Int = 8443) {
        val intent = Intent(context, ServerService::class.java).apply {
            putExtra("httpPort", httpPort)
            putExtra("httpsPort", httpsPort)
        }
        context.startService(intent)
    }

    private fun showPersistentNotification() {
        val channelId = "server_status"
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Server Status", NotificationManager.IMPORTANCE_LOW)
            notificationManager.createNotificationChannel(channel)
        }

        val stopIntent = Intent(context, ServerActionReceiver::class.java).apply {
            action = "STOP_SERVER"
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            context, 0, stopIntent, 
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("FinTrack Server Online")
            .setContentText("Access from: ${_httpsUrl.value}")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop Server", stopPendingIntent)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun hideNotification() {
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_ID)
    }

    private fun addLog(client: String, reason: String) {
        _terminationLogs.value = (listOf(TerminationLog(System.currentTimeMillis(), client, reason)) + _terminationLogs.value).take(30)
    }

    fun clearLogs() {
        _terminationLogs.value = emptyList()
    }

    private fun parsePairingId(raw: String) = raw.trim().lowercase().removePrefix("fintrack:")

    private fun isExpired(s: PairingSession, now: Long = System.currentTimeMillis()) = now - s.createdAt > PAIRING_TTL_MS

    private fun prunePairings(now: Long = System.currentTimeMillis()) {
        pendingPairings.entries.removeIf { isExpired(it.value, now) }
        pairingRateLimit.entries.removeIf { now - it.value > 60_000 }
        requestWindows.entries.removeIf { now - it.value[0] >= 60_000L }
        validSessions.entries.removeIf { now - it.value.createdAt >= SESSION_TTL_MS || now - it.value.lastActive >= SESSION_IDLE_MS }
        val live = validSessions.keys
        if (_activeClients.value.keys.any { it !in live }) {
            _activeClients.update { m -> m.filterKeys { it in live } }
        }
    }

    fun lookupPairing(raw: String): PairingRequest? {
        val s = pendingPairings[parsePairingId(raw)] ?: return null
        if (isExpired(s) || s.authorized) return null
        return PairingRequest(s.id, s.ip, s.userAgent, s.code, _certFingerprint.value)
    }

    fun authorizePairing(pairingId: String, allowWrite: Boolean = false): Boolean {
        val s = pendingPairings[parsePairingId(pairingId)] ?: return false
        if (isExpired(s)) {
            pendingPairings.remove(s.id, s)
            return false
        }
        s.allowWrite = allowWrite
        s.authorized = true
        addLog("Auth", "Pairing approved for ${s.ip} (${if (allowWrite) "read/write" else "read-only"})")
        return true
    }

    private fun issueToken(session: WebSession): String {
        val jti = randomToken(16)
        
        val jwt = JWT.create()
            .withJWTId(jti)
            .withAudience(jwtAudience)
            .withIssuer(jwtIssuer)
            .withExpiresAt(Date(System.currentTimeMillis() + SESSION_TTL_MS))
            .sign(Algorithm.HMAC256(jwtSecret))
        validSessions[jti] = session
        _activeClients.update {
            it + (jti to ClientConnection(session.ip, System.currentTimeMillis(), session.userAgent, jti))
        }
        return jwt
    }

    fun disconnectClient(sessionId: String) {
        val removed = validSessions.remove(sessionId)
        _activeClients.update { it - sessionId }
        addLog("Client", "Session revoked: ${removed?.ip ?: "unknown"}")
    }

    fun revokeAllSessions() {
        validSessions.clear()
        _activeClients.value = emptyMap()
        jwtSecret = randomToken()
        addLog("Client", "All sessions revoked")
    }

    private suspend fun respondSaveError(call: ApplicationCall, e: Exception) {
        Log.e("ServerManager", "Request failed", e)
        val badInput = e is io.ktor.server.plugins.BadRequestException ||
            e is kotlinx.serialization.SerializationException ||
            e is io.ktor.server.request.ContentTransformationException ||
            e is io.ktor.serialization.ContentConvertException
        if (badInput) call.respond(HttpStatusCode.BadRequest, "Invalid request")
        else call.respond(HttpStatusCode.InternalServerError, "Save failed")
    }

    private suspend fun validateTransaction(dto: TransactionDto): String? {
        if (!dto.amount.isFinite() || dto.amount <= 0.0 || dto.amount > 1.0e12) return "Invalid amount"
        try { LocalDate.parse(dto.date) } catch (e: Exception) { return "Invalid date" }
        if (!Regex("^([01]\\d|2[0-3]):[0-5]\\d(:[0-5]\\d)?$").matches(dto.time)) return "Invalid time"
        if ((dto.note?.length ?: 0) > 2000 || (dto.tags?.length ?: 0) > 500 || (dto.subName?.length ?: 0) > 200) return "Field too long"
        if (dto.subFrequency != null && dto.subFrequency < 0) return "Invalid frequency"
        val accountIds = repository.getAllAccounts().first().map { it.id }.toSet()
        if (dto.accountId !in accountIds) return "Unknown account"
        if (dto.toAccountId != null && (dto.toAccountId !in accountIds || dto.toAccountId == dto.accountId)) return "Invalid transfer account"
        if (dto.categoryId != null && repository.getAllCategories().first().none { it.id == dto.categoryId }) return "Unknown category"
        val partyIds = repository.getAllParties().first().map { it.id }.toSet()
        for (pid in listOf(dto.partyId, dto.toPartyId)) {
            if (pid != null && pid !in partyIds) return "Unknown party"
        }
        return null
    }

    private fun isPrivateClient(addr: String): Boolean = try {
        val a = java.net.InetAddress.getByName(addr.substringBefore('%'))
        a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress ||
            (a is java.net.Inet6Address && (a.address[0].toInt() and 0xFE) == 0xFC)
    } catch (e: Exception) {
        false
    }

    @Volatile private var tlsPassword: String = ""

    private fun loadOrCreateKeyStore(ip: String): java.security.KeyStore? {
        val alias = "fintrack"
        
        File(context.filesDir, "fintrack_keystore.jks").delete()
        val file = File(context.filesDir, "fintrack_tls.p12")

        var stored = EncryptedPrefsHelper.getString("server_tls_pw", null)
        if (stored.isNullOrEmpty()) {
            stored = randomToken()
            EncryptedPrefsHelper.putString("server_tls_pw", stored)
            file.delete()
        }
        val password: String = stored
        tlsPassword = password
        val certIp = EncryptedPrefsHelper.getString("server_tls_ip", null)

        val existing: java.security.KeyStore? = try {
            if (file.exists() && certIp == ip) {
                java.security.KeyStore.getInstance("PKCS12").apply {
                    file.inputStream().use { load(it, password.toCharArray()) }
                }
            } else null
        } catch (e: Exception) {
            Log.w("ServerManager", "Existing keystore unusable, regenerating", e)
            null
        }
        val existingCert = existing?.getCertificate(alias) as? X509Certificate
        val stillValid = existingCert != null &&
            existingCert.notAfter.time - System.currentTimeMillis() > 7L * 24 * 60 * 60 * 1000

        val result: java.security.KeyStore? = if (stillValid) existing else try {
            val ks = X509SelfSignedGenerator.newSelfSignedKeyStore(
                alias, password, "fintrack",
                ipSans = listOf(ip, "127.0.0.1"), dnsSans = listOf("localhost")
            )
            FileOutputStream(file).use { ks.store(it, password.toCharArray()) }
            EncryptedPrefsHelper.putString("server_tls_ip", ip)
            ks
        } catch (e: Exception) {
            Log.e("ServerManager", "TLS certificate generation failed", e)
            null
        }
        (result?.getCertificate(alias) as? X509Certificate)?.let {
            _certFingerprint.value = MessageDigest.getInstance("SHA-256").digest(it.encoded)
                .joinToString(":") { b -> "%02X".format(b) }
        }
        return result
    }

    fun stopServerSync() {
        if (_isStopping.value) return
        _isStopping.value = true
        try {
            server?.stop(500, 1000)
            server = null
            addLog("Server", "Server stopped")
        } catch (e: Exception) {
            Log.e("ServerManager", "Error stopping server", e)
        } finally {
            serverJob?.cancel()
            serverJob = null
            _isRunning.value = false
            _httpUrl.value = null
            _activeClients.value = emptyMap()
            pendingPairings.clear()
            
            validSessions.clear()
            jwtSecret = randomToken()
            _httpsUrl.value = null
            _certFingerprint.value = null
            _isStopping.value = false
        }
    }

    fun stopServerInternal() {
        if (_isStopping.value) return
        serverScope.launch {
            stopServerSync()
        }
    }

    fun stopServer() {
        context.stopService(Intent(context, ServerService::class.java))
    }

    fun restartServer(httpPort: Int = 8080, httpsPort: Int = 8443) {
        serverScope.launch {
            if (_isRunning.value || _isStopping.value) {
                _isStopping.value = true
                try {
                    server?.stop(500, 1000)
                    server = null
                } catch (e: Exception) {
                    Log.e("ServerManager", "Error stopping server", e)
                }
                serverJob?.cancel()
                serverJob = null
                _isRunning.value = false
                _httpUrl.value = null
                _activeClients.value = emptyMap()
                pendingPairings.clear()
                validSessions.clear()
                jwtSecret = randomToken()
                _httpsUrl.value = null
                _certFingerprint.value = null
                _isStopping.value = false
            }
            startServer(httpPort, httpsPort)
        }
    }

    private fun getLocalIpAddress(): String? {
        
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
            if (cm != null) {
                @Suppress("DEPRECATION")
                val lanNetworks = cm.allNetworks.mapNotNull { n ->
                    val caps = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
                    val lp = cm.getLinkProperties(n) ?: return@mapNotNull null
                    if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)) return@mapNotNull null
                    if (caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) &&
                        !caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)) return@mapNotNull null
                    val rank = when {
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> 0
                        caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> 1
                        else -> 2
                    }
                    rank to lp
                }.sortedBy { it.first }
                for ((_, lp) in lanNetworks) {
                    val addr = lp.linkAddresses.map { it.address }
                        .firstOrNull { it is java.net.Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress }
                    if (addr != null) return addr.hostAddress
                }
            }
        } catch (ex: Exception) {
            Log.e("ServerManager", "ConnectivityManager IP lookup failed", ex)
        }

        try {
            val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val wifiIp = wifiManager?.connectionInfo?.ipAddress ?: 0
            if (wifiIp != 0) {
                val formattedIp = String.format(
                    Locale.US, "%d.%d.%d.%d",
                    wifiIp and 0xff,
                    wifiIp shr 8 and 0xff,
                    wifiIp shr 16 and 0xff,
                    wifiIp shr 24 and 0xff
                )
                if (formattedIp != "0.0.0.0") return formattedIp
            }

            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
    
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap") || name.startsWith("softap") || name.startsWith("swlan")) {
                    for (addr in intf.inetAddresses) {
                        if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                            return addr.hostAddress
                        }
                    }
                }
            }

            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val name = intf.name.lowercase()
                if (name.startsWith("rmnet") || name.startsWith("ccmnni") || name.startsWith("tun") || name.startsWith("dummy") || name.startsWith("p2p")) continue
                for (addr in intf.inetAddresses) {
                    if (!addr.isLoopbackAddress && addr is java.net.Inet4Address) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (ex: Exception) {
            Log.e("ServerManager", "Error getting IP address", ex)
        }
        return null
    }

    private fun generateQrBitmap(content: String): Bitmap {
        return BarcodeEncoder().encodeBitmap(content, BarcodeFormat.QR_CODE, 400, 400)
    }

    private fun toDto(detail: TransactionWithDetails) = TransactionDto(
        id = detail.transaction.id,
        date = detail.transaction.date,
        time = detail.transaction.time,
        accountId = detail.transaction.accountId,
        toAccountId = detail.transaction.toAccountId,
        categoryId = detail.transaction.categoryId,
        amount = detail.transaction.amount,
        note = detail.transaction.note,
        tags = detail.transaction.tags,
        transactionNumber = detail.transaction.transactionNumber,
        partyId = detail.transaction.partyId,
        toPartyId = detail.transaction.toPartyId,
        subName = detail.transaction.subName,
        subFrequency = detail.transaction.subFrequency,
        subFrequencyUnit = detail.transaction.subFrequencyUnit,
        subEffectiveFrom = detail.subEffectiveFrom,
        categoryName = detail.categoryName,
        categoryType = detail.categoryType,
        accountName = detail.accountName,
        toAccountName = detail.toAccountName,
        partyName = detail.partyName,
        toPartyName = detail.toPartyName,
        isReconciled = detail.transaction.isReconciled
    )

    private fun toEntity(dto: TransactionDto) = TransactionLegacy(
        id = dto.id,
        date = dto.date,
        time = dto.time,
        accountId = dto.accountId,
        toAccountId = dto.toAccountId,
        categoryId = if (dto.toAccountId != null) null else dto.categoryId,
        amount = dto.amount,
        note = dto.note,
        tags = dto.tags,
        transactionNumber = dto.transactionNumber,
        partyId = dto.partyId,
        toPartyId = dto.toPartyId,
        subName = dto.subName,
        subFrequency = dto.subFrequency,
        subFrequencyUnit = dto.subFrequencyUnit,
        isReconciled = dto.isReconciled
    )

    @Volatile private var cachedWebClientJs: String? = null
    private fun getWebClientJs(): String {
        return cachedWebClientJs ?: try {
            context.assets.open("web_client.js").bufferedReader().use { it.readText() }
                .also { cachedWebClientJs = it }
        } catch (e: Exception) {
            Log.e("ServerManager", "Error reading web_client.js asset", e)
            "/* web client unavailable */"
        }
    }

    @Volatile private var cachedWebClientHtml: String? = null

    private fun getWebClientHtml(): String {
        return cachedWebClientHtml ?: try {
            context.assets.open("web_client.html").bufferedReader().use { it.readText() }
                .also { cachedWebClientHtml = it }
        } catch (e: Exception) {
            Log.e("ServerManager", "Error reading web_client.html asset", e)
            "<html><body><h1>Error loading web client</h1><p>${e.message}</p></body></html>"
        }
    }

    companion object {
        const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

        fun needsLocalNetworkPermission(): Boolean = Build.VERSION.SDK_INT >= 37

        fun hasLocalNetworkPermission(context: Context): Boolean =
            !needsLocalNetworkPermission() ||
                androidx.core.content.ContextCompat.checkSelfPermission(context, LOCAL_NETWORK_PERMISSION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED

        @Volatile private var INSTANCE: ServerManager? = null
        fun getInstance(context: Context, repository: FinanceRepository): ServerManager {
            return INSTANCE ?: synchronized(this) { INSTANCE ?: ServerManager(context.applicationContext, repository).also { INSTANCE = it } }
        }
    }
}
