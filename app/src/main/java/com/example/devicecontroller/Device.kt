package com.example.devicecontroller

/** Isang device na nakita sa network. */
data class Device(
    val host: String,
    var name: String,
    var port: Int,
    var type: String,
    var selected: Boolean = false
)

/** Mga protocol na puwedeng gamitin sa pagpapadala ng command. */
enum class Protocol(val label: String) {
    HTTP_GET("HTTP GET"),
    HTTP_POST("HTTP POST"),
    TCP("TCP"),
    UDP("UDP")
}
