package eu.kanade.tachiyomi.ui.download.anime

import android.view.View
import androidx.recyclerview.widget.RecyclerView
import eu.davidea.flexibleadapter.FlexibleAdapter
import eu.davidea.flexibleadapter.items.AbstractSectionableItem
import eu.davidea.flexibleadapter.items.IFlexible
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.download.anime.model.AnimeDownload

class AnimeDownloadItem(
    val download: AnimeDownload,
    header: AnimeDownloadHeaderItem,
    /**
     * Explicit-hentai work below the ALL tier: titles render
     * masked (mirroring colored downloads). The row menu
     * (cancel/delete, reorder) stays available; queue rows
     * have no open action and render no cover to mask.
     * Part of equals/hashCode so a tier flip rebinds rows.
     */
    val masked: Boolean = false,
) : AbstractSectionableItem<AnimeDownloadHolder, AnimeDownloadHeaderItem>(header) {

    override fun getLayoutRes(): Int {
        return R.layout.download_item
    }

    /**
     * Returns a new view holder for this item.
     *
     * @param view The view of this item.
     * @param adapter The adapter of this item.
     */
    override fun createViewHolder(
        view: View,
        adapter: FlexibleAdapter<IFlexible<RecyclerView.ViewHolder>>,
    ): AnimeDownloadHolder {
        return AnimeDownloadHolder(view, adapter as AnimeDownloadAdapter)
    }

    /**
     * Binds the given view holder with this item.
     *
     * @param adapter The adapter of this item.
     * @param holder The holder to bind.
     * @param position The position of this item in the adapter.
     * @param payloads List of partial changes.
     */
    override fun bindViewHolder(
        adapter: FlexibleAdapter<IFlexible<RecyclerView.ViewHolder>>,
        holder: AnimeDownloadHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        holder.bind(download, masked)
    }

    /**
     * Returns true if this item is draggable.
     */
    override fun isDraggable(): Boolean {
        return true
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other is AnimeDownloadItem) {
            return download.episode.id == other.download.episode.id &&
                masked == other.masked
        }
        return false
    }

    override fun hashCode(): Int {
        return 31 * download.episode.id.toInt() + masked.hashCode()
    }
}
