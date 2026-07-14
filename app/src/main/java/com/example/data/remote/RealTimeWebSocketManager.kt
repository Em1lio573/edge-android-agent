package com.example.data.remote

import okhttp3.*

class RealTimeWebSocketManager(private val token: String, private val baseUrl: String) {
    private val client = OkHttpClient()
    private var webSocket: WebSocket? = null

    interface WebSocketListenerCallback {
        fun onMessageReceived(text: String)
        fun onFailure(t: Throwable)
    }

    fun connect(callback: WebSocketListenerCallback) {
        // En los parámetros puedes pasar el token si tu ruta exige autenticación
        var wsUrl = baseUrl.replace("http://", "ws://").replace("https://", "wss://")
        if (!wsUrl.endsWith("/")) {
            wsUrl += "/"
        }
        val targetUrl = "${wsUrl}api/v1/ws?token=$token"

        val request = Request.Builder()
            .url(targetUrl)
            .build()

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                // Conexión exitosa
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                callback.onMessageReceived(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                callback.onFailure(t)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                // Conexión terminada
            }
        }

        webSocket = client.newWebSocket(request, listener)
    }

    fun sendMessage(text: String) {
        webSocket?.send(text)
    }

    fun disconnect() {
        webSocket?.close(1000, "App closed")
    }
}
