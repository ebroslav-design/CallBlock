package com.example.callblocker

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.example.callblocker.databinding.ItemCallBinding

class CallLogAdapter(
    private val onItemClick: (CallLogItem) -> Unit
) : RecyclerView.Adapter<CallLogAdapter.CallViewHolder>() {

    private var items: List<CallLogItem> = emptyList()

    fun submitList(newItems: List<CallLogItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CallViewHolder {
        val binding = ItemCallBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return CallViewHolder(binding)
    }

    override fun onBindViewHolder(holder: CallViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class CallViewHolder(private val binding: ItemCallBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: CallLogItem) {
            binding.tvCallNumber.text = item.number
            binding.tvCallName.text = item.name.ifBlank { "Неизвестный" }
            binding.tvCallSim.text = if (item.simSlot > 0) "SIM ${item.simSlot}" else ""

            val (statusText, colorRes) = if (item.isBlocked) {
                "Заблокирован" to R.color.danger
            } else {
                "Входящий (разрешён)" to R.color.status_ok_text
            }
            
            binding.tvCallStatus.text = statusText
            binding.tvCallStatus.setTextColor(ContextCompat.getColor(binding.root.context, colorRes))

            binding.root.setOnClickListener { onItemClick(item) }
        }
    }
}
