package ru.waybill

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class CaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val svc = CaptureService.instance
        if (svc == null) {
            Toast.makeText(context, "Служба «Считывание заявок» выключена", Toast.LENGTH_SHORT).show()
        } else {
            svc.capture()
        }
    }
}
