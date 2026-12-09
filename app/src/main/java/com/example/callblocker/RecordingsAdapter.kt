package com.example.callblocker

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.callblocker.databinding.ItemRecordingBinding

class RecordingsAdapter(
    private val onPlayClick: (RecordingItem) -> Unit,
    private val onDeleteClick: (RecordingItem) -> Unit
) : RecyclerView.Adapter<RecordingsAdapter.RecViewHolder>() {

    private var items: List<RecordingItem> = emptyList()

    fun submitList(newItems: List<RecordingItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecViewHolder {
        val binding = ItemRecordingBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RecViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RecViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class RecViewHolder(private val binding: ItemRecordingBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: RecordingItem) {
            val rawNumber = item.number.trim()
            val isUnknown = rawNumber.isEmpty() || rawNumber.equals("unknown", ignoreCase = true)
            val displayNumber = if (isUnknown) "Неизвестный номер" else rawNumber
            val contactName = if (isUnknown) null else resolveContactName(binding.root.context, rawNumber)

            binding.tvRecNumber.text = if (!contactName.isNullOrBlank()) {
                "$contactName • $displayNumber"
            } else {
                displayNumber
            }
            binding.tvRecDetails.text = "${item.dateFormatted} • ${item.sizeKb} КБ (AAC)"
            binding.btnPlayRecording.setOnClickListener { onPlayClick(item) }
            binding.btnDeleteRecording.setOnClickListener { onDeleteClick(item) }
        }
    }

    private fun resolveContactName(context: Context, phoneNumber: String): String? {
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(phoneNumber)
        )
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else {
                    null
                }
            }
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }
}
