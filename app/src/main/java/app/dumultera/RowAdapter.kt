package app.dumultera

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.ImageView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import coil.dispose
import coil.load
import com.google.android.material.checkbox.MaterialCheckBox

/** Adapter daftar file/folder. Klik baris = buka/tutup folder atau centang file; klik kotak = centang. */
class RowAdapter(
    private val onCheck: (Row) -> Unit,
    private val onClick: (Row) -> Unit,
) : ListAdapter<Row, RowAdapter.VH>(DIFF) {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val arrow: TextView = v.findViewById(R.id.arrow)
        val checkArea: View = v.findViewById(R.id.checkArea)
        val check: MaterialCheckBox = v.findViewById(R.id.check)
        val thumb: ImageView = v.findViewById(R.id.thumb)
        val name: TextView = v.findViewById(R.id.rowName)
        val meta: TextView = v.findViewById(R.id.rowMeta)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_row, parent, false))

    override fun onBindViewHolder(holder: VH, position: Int) {
        val row = getItem(position)
        val density = holder.itemView.resources.displayMetrics.density
        val startPad = ((8 + row.depth * 18) * density).toInt()
        holder.itemView.setPaddingRelative(startPad, 0, (8 * density).toInt(), 0)

        holder.arrow.visibility = if (row.isFolder && !row.inSearch) View.VISIBLE else View.INVISIBLE
        holder.arrow.text = if (row.expanded) "▾" else "▸"

        holder.check.checkedState = when (row.check) {
            CHECK_ALL -> MaterialCheckBox.STATE_CHECKED
            CHECK_SOME -> MaterialCheckBox.STATE_INDETERMINATE
            else -> MaterialCheckBox.STATE_UNCHECKED
        }
        if (row.isFolder) {
            holder.thumb.dispose()
            holder.thumb.visibility = View.GONE
        } else {
            holder.thumb.visibility = View.VISIBLE
            if (row.thumb.isNotEmpty()) {
                holder.thumb.load(row.thumb) {
                    crossfade(true)
                    placeholder(R.drawable.thumb_placeholder)
                    error(R.drawable.thumb_placeholder)
                }
            } else {
                holder.thumb.dispose()
                holder.thumb.setImageResource(R.drawable.thumb_placeholder)
            }
        }
        holder.name.text = row.name
        holder.meta.text = if (row.isFolder) {
            val meta = holder.itemView.context.getString(R.string.folder_meta, row.fileCount, formatSize(row.sizeBytes))
            if (row.sub.isNotEmpty()) row.sub + " · " + meta else meta
        } else if (row.sub.isNotEmpty()) {
            row.sub + " · " + formatSize(row.sizeBytes)
        } else {
            formatSize(row.sizeBytes)
        }

        holder.itemView.setOnClickListener { onClick(row) }
        holder.checkArea.setOnClickListener { onCheck(row) }
    }

    private companion object {
        val DIFF = object : DiffUtil.ItemCallback<Row>() {
            override fun areItemsTheSame(a: Row, b: Row) = a.id == b.id
            override fun areContentsTheSame(a: Row, b: Row) = a == b
        }
    }
}
