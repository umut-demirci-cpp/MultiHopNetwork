package com.bil499.multihopnetwork.ble

interface BleTransport {

    fun startAdvertising()

    fun stopAdvertising()

    fun startScanning()

    fun stopScanning()

}