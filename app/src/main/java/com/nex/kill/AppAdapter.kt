package com.nex.kill

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.nex.kill.databinding.ItemAppBinding

class AppAdapter(
    ctx: Context,
    private val isSelected: (String) -> Boolean,
    private val onToggle: (AppItem) -> Unit
) : ListAdapter<AppItem, AppAdapter.VH>(DIFF) {

    private val appCtx = ctx.applicationContext
    private val sActive = ctx.getString(R.string.status_active)
    private val sStopped = ctx.getString(R.string.status_stopped)
    private val sSystem = ctx.getString(R.string.tag_system)
    private val cActive = ctx.getColor(R.color.success_text)
    private val cStopped = ctx.getColor(R.color.on_surface_variant)

    class VH(val b: ItemAppBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val vh = VH(ItemAppBinding.inflate(LayoutInflater.from(parent.context), parent, false))
        vh.b.root.setOnClickListener {
            val pos = vh.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onToggle(getItem(pos))
                notifyItemChanged(pos, PAY)
            }
        }
        return vh
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val a = getItem(position)
        holder.b.name.text = a.label
        holder.b.pkg.text = a.pkg
        val status = if (a.stopped) sStopped else sActive
        holder.b.meta.text = if (a.system) "$status • $sSystem" else status
        holder.b.meta.setTextColor(if (a.stopped) cStopped else cActive)
        holder.b.check.isChecked = isSelected(a.pkg)
        IconLoader.load(appCtx, a.pkg, holder.b.icon)
    }

    override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty()) {
            onBindViewHolder(holder, position)
        } else {
            holder.b.check.isChecked = isSelected(getItem(position).pkg)
        }
    }

    companion object {
        val PAY = Any()
        private val DIFF = object : DiffUtil.ItemCallback<AppItem>() {
            override fun areItemsTheSame(oldItem: AppItem, newItem: AppItem) = oldItem.pkg == newItem.pkg
            override fun areContentsTheSame(oldItem: AppItem, newItem: AppItem) = oldItem == newItem
        }
    }
}
