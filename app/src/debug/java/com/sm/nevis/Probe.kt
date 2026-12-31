package com.sm.nevis

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Debug and -Pprobe builds only: a recorded clip (files/clip.wav) in place of the microphone, and the older ways of writing. */
class Probe : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        i.getStringExtra("clip")?.let { name ->
            Ear.fake = (c.getExternalFilesDir(null)?.let { File(it, name) }?.takeIf { it.exists() } ?: File(c.filesDir, name)).takeIf { it.exists() }?.readBytes()?.let { b ->
                val s = ByteBuffer.wrap(b, 44, b.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                ShortArray(s.remaining()).also { s.get(it) }
            }
            Log.i("Nevis", "clip $name: ${Ear.fake?.size}")
        }
        i.getStringExtra("near")?.let { Models.near = it }
        if (i.hasExtra("nodes")) Pen.nodesOnly = i.getBooleanExtra("nodes", false)
    }
}
