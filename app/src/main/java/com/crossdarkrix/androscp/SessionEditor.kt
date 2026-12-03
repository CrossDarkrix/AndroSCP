package com.crossdarkrix.androscp

import android.app.Activity
import android.app.AlertDialog
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/**
 * The add/edit session dialog, shared by the session list screen and
 * the browser's tab picker ("new connection"). [sessions] is the
 * caller's mutable copy; the dialog saves through SessionStore and
 * reports the saved index back through [onSaved].
 */
object SessionEditor {

    private fun field(
        act: Activity, label: String, initial: String, hint: String = ""
    ): Pair<LinearLayout, EditText> {
        val wrap = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        wrap.addView(TextView(act).apply { text = label })
        val et = EditText(act).apply {
            setText(initial)
            this.hint = hint
            setSingleLine(true)
        }
        wrap.addView(et)
        return wrap to et
    }

    fun show(
        act: Activity,
        sessions: MutableList<Session>,
        index: Int,
        onSaved: (Int) -> Unit
    ) {
        val s = if (index >= 0) sessions[index].copy() else Session()
        val scroll = ScrollView(act)
        val form = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 16, 32, 16)
        }
        scroll.addView(form)

        val (wName, etName) = field(act, L.s("f_name"), s.name, L.s("name_hint"))
        val (wHost, etHost) = field(act, L.s("f_host"), s.host, L.s("host_hint"))
        val (wPort, etPort) = field(act, L.s("f_port"), s.port.toString())
        val (wUser, etUser) = field(act, L.s("f_user"), s.user)
        val (wPass, etPass) = field(act, L.s("f_pass"), s.pass)
        val (wBase, etBase) = field(act, L.s("f_base"), s.basePath, "/")

        val protoLabel = TextView(act).apply { text = L.s("f_proto") }
        val spinner = Spinner(act)
        spinner.adapter = ArrayAdapter(
            act, android.R.layout.simple_spinner_dropdown_item,
            Proto.values().map { it.label })
        spinner.setSelection(s.proto.ordinal)
        spinner.setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) {
                if (etPort.text.toString().toIntOrNull() == s.port || etPort.text.isEmpty()) {
                    etPort.setText(Proto.values()[pos].defaultPort.toString())
                }
            }
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        })

        form.addView(wName)
        form.addView(protoLabel)
        form.addView(spinner)
        form.addView(wHost)
        form.addView(wPort)
        form.addView(wUser)
        form.addView(wPass)
        form.addView(wBase)

        AlertDialog.Builder(act)
            .setTitle(if (index >= 0) L.s("edit_session_title") else L.s("add_session_title"))
            .setView(scroll)
            .setPositiveButton(L.s("save")) { _, _ ->
                s.name = etName.text.toString().ifBlank { etHost.text.toString() }
                s.proto = Proto.values()[spinner.selectedItemPosition]
                s.host = etHost.text.toString().trim()
                s.port = etPort.text.toString().toIntOrNull() ?: s.proto.defaultPort
                s.user = etUser.text.toString()
                s.pass = etPass.text.toString()
                s.basePath = etBase.text.toString().ifBlank { "/" }
                if (s.host.isEmpty()) {
                    Toast.makeText(act, L.s("host_required"), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val savedIndex: Int
                if (index >= 0) {
                    sessions[index] = s
                    savedIndex = index
                } else {
                    sessions.add(s)
                    savedIndex = sessions.size - 1
                }
                SessionStore.save(act, sessions)
                onSaved(savedIndex)
            }
            .setNegativeButton(L.s("cancel"), null)
            .show()
    }
}
