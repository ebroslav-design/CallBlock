package com.example.callblocker

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.example.callblocker.databinding.ItemRuleBinding

class RulesAdapter(
    private val onDelete: (BlockRule) -> Unit
) : RecyclerView.Adapter<RulesAdapter.RuleViewHolder>() {

    private var items: List<BlockRule> = emptyList()

    fun submitList(newItems: List<BlockRule>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RuleViewHolder {
        val binding = ItemRuleBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return RuleViewHolder(binding)
    }

    override fun onBindViewHolder(holder: RuleViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class RuleViewHolder(private val binding: ItemRuleBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(rule: BlockRule) {
            binding.tvRuleValue.text = when (rule.type) {
                "region" -> "Код региона: ${rule.value}"
                "keyword" -> "Слово: «${rule.value}»"
                else -> "Номер: ${rule.value}"
            }
            val simText = when (rule.sim) {
                1 -> "Только SIM 1"
                2 -> "Только SIM 2"
                else -> "Обе SIM"
            }
            binding.tvRuleMeta.text = simText
            binding.btnDeleteRule.setOnClickListener { onDelete(rule) }
        }
    }
}
