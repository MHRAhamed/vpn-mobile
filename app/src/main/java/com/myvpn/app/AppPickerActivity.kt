package com.myvpn.app

import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import java.util.concurrent.Executors

/**
 * Lets the user choose whether ALL apps use the VPN or only SELECTED apps.
 */
class AppPickerActivity : AppCompatActivity() {

    private data class AppItem(
        val label: String,
        val packageName: String,
        val icon: Drawable
    )

    private lateinit var modeGroup: RadioGroup
    private lateinit var radioAll: RadioButton
    private lateinit var radioSelected: RadioButton
    private lateinit var searchInput: EditText
    private lateinit var recyclerView: RecyclerView
    private lateinit var loadingBar: ProgressBar
    private lateinit var saveButton: MaterialButton

    private val allApps = mutableListOf<AppItem>()
    private val selectedPackages = mutableSetOf<String>()
    private val adapter = AppAdapter()
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_app_picker)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }

        modeGroup = findViewById(R.id.modeGroup)
        radioAll = findViewById(R.id.radioAllApps)
        radioSelected = findViewById(R.id.radioSelectedApps)
        searchInput = findViewById(R.id.searchInput)
        recyclerView = findViewById(R.id.appsRecyclerView)
        loadingBar = findViewById(R.id.loadingBar)
        saveButton = findViewById(R.id.saveButton)

        selectedPackages.addAll(ConfigStorage.getSelectedPackages(this))
        val selectedOnly = ConfigStorage.isSelectedAppsOnly(this)
        if (selectedOnly) {
            radioSelected.isChecked = true
        } else {
            radioAll.isChecked = true
        }

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        modeGroup.setOnCheckedChangeListener { _, _ -> updateListVisibility() }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                applyFilter(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })

        saveButton.setOnClickListener {
            ConfigStorage.saveAppSelection(
                context = this,
                selectedAppsOnly = radioSelected.isChecked,
                packages = selectedPackages
            )
            finish()
        }

        updateListVisibility()
        loadInstalledApps()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    private fun updateListVisibility() {
        val showList = radioSelected.isChecked
        searchInput.visibility = if (showList) View.VISIBLE else View.GONE
        recyclerView.visibility = if (showList && allApps.isNotEmpty()) View.VISIBLE else View.GONE
        if (!showList) loadingBar.visibility = View.GONE
    }

    private fun loadInstalledApps() {
        loadingBar.visibility = if (radioSelected.isChecked) View.VISIBLE else View.GONE
        executor.execute {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(intent, 0)
            val seen = mutableSetOf<String>()
            val items = ArrayList<AppItem>()

            for (info in resolveInfos) {
                val pkg = info.activityInfo.packageName
                if (pkg == packageName || !seen.add(pkg)) continue
                val label = info.loadLabel(pm).toString()
                val icon = info.loadIcon(pm)
                items.add(AppItem(label = label, packageName = pkg, icon = icon))
            }

            items.sortBy { it.label.lowercase() }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allApps.clear()
                allApps.addAll(items)
                loadingBar.visibility = View.GONE
                applyFilter(searchInput.text?.toString().orEmpty())
                updateListVisibility()
            }
        }
    }

    private fun applyFilter(query: String) {
        val q = query.trim().lowercase()
        val filtered = if (q.isEmpty()) {
            allApps.toList()
        } else {
            allApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }
        adapter.submitList(filtered)
    }

    private inner class AppAdapter : RecyclerView.Adapter<AppAdapter.ViewHolder>() {

        private var items: List<AppItem> = emptyList()

        fun submitList(newItems: List<AppItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_app_row, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = items[position]
            holder.icon.setImageDrawable(item.icon)
            holder.name.text = item.label
            holder.pkg.text = item.packageName
            holder.checkBox.setOnCheckedChangeListener(null)
            holder.checkBox.isChecked = selectedPackages.contains(item.packageName)

            val toggle = {
                val next = !selectedPackages.contains(item.packageName)
                if (next) selectedPackages.add(item.packageName)
                else selectedPackages.remove(item.packageName)
                holder.checkBox.isChecked = next
            }

            holder.itemView.setOnClickListener { toggle() }
            holder.checkBox.setOnClickListener {
                if (holder.checkBox.isChecked) selectedPackages.add(item.packageName)
                else selectedPackages.remove(item.packageName)
            }
        }

        override fun getItemCount(): Int = items.size

        inner class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.appIcon)
            val name: TextView = view.findViewById(R.id.appName)
            val pkg: TextView = view.findViewById(R.id.appPackage)
            val checkBox: CheckBox = view.findViewById(R.id.appCheckBox)
        }
    }
}
