package com.powermusic.ui.adapter;

import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.powermusic.R;
import com.powermusic.data.AudioLibraryRepository;
import com.powermusic.model.Track;
import com.powermusic.ui.theme.NeonPalette;
import com.powermusic.ui.theme.UiStyleMode;
import com.powermusic.util.TimeFormatter;
import com.google.android.material.imageview.ShapeableImageView;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

public class TrackAdapter extends RecyclerView.Adapter<TrackAdapter.TrackViewHolder> {
    private static final String PAYLOAD_PLAY_STATE = "payload_play_state";
    private static final String PAYLOAD_STYLE = "payload_style";

    public interface OnTrackClickListener {
        void onTrackClicked(Track track, int position);
        void onTrackMoreClicked(Track track, View anchorView);
        void onTrackDeleteClicked(Track track, int position);
    }

    private final List<Track> items = new ArrayList<>();
    /**
     * DiffUtil runs here, never on the main thread (large libraries).
     * Owned by the host activity: {@link #shutdown()} from its onDestroy
     * stops the thread instead of leaking one idle daemon per activity
     * recreation. Lazily recreated by {@link #ensureDiffExecutor()} so a
     * stray submitList after shutdown (or adapter reuse) still works
     * instead of silently keeping a stale list. Detach from the
     * RecyclerView deliberately does NOT shut it down: the same adapter
     * may be re-attached.
     */
    private volatile ExecutorService diffExecutor;
    private final Object diffExecutorLock = new Object();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /** Only the newest submitted list may be applied. */
    private final AtomicInteger submitGeneration = new AtomicInteger(0);
    private final AudioLibraryRepository repository;
    private final OnTrackClickListener listener;
    private String currentTrackId = null;
    private boolean isPlaying = false;
    private NeonPalette activePalette = NeonPalette.DEFAULT;
    private int cachedTextSecondary = 0;
    private int cachedTextPrimary = 0;
    private UiStyleMode uiStyleMode = UiStyleMode.NEON_WAVE_V2;
    private RecyclerView recyclerView;

    public TrackAdapter(AudioLibraryRepository repository, OnTrackClickListener listener) {
        this.repository = repository;
        this.listener = listener;
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        String id = items.get(position).getId();
        long hash = 0xcbf29ce484222325L;
        for (int i = 0; i < id.length(); i++) {
            hash ^= id.charAt(i);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    /**
     * Computes the diff off the main thread and applies it on the main
     * thread. Rapid submissions (search typing, filter switches) supersede
     * each other: a stale diff is dropped, never dispatched against a list
     * it was not computed from.
     */
    public void submitList(List<Track> newTracks) {
        // Defensive copy: callers mutate and resubmit the same list instance.
        final List<Track> next = newTracks != null ? new ArrayList<>(newTracks) : new ArrayList<>();
        final List<Track> previous = new ArrayList<>(items);
        final int generation = submitGeneration.incrementAndGet();
        try {
            ensureDiffExecutor().execute(() -> {
                // ID/content guard: identical rows in identical order is a
                // no-op (the common re-submit on every refresh).
                if (next.size() == previous.size()) {
                    boolean identical = true;
                    for (int i = 0; i < next.size(); i++) {
                        if (!sameRowContent(previous.get(i), next.get(i))) {
                            identical = false;
                            break;
                        }
                    }
                    if (identical) return;
                }
                DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
                    @Override
                    public int getOldListSize() {
                        return previous.size();
                    }

                    @Override
                    public int getNewListSize() {
                        return next.size();
                    }

                    @Override
                    public boolean areItemsTheSame(int oldPos, int newPos) {
                        return Objects.equals(previous.get(oldPos).getId(), next.get(newPos).getId());
                    }

                    @Override
                    public boolean areContentsTheSame(int oldPos, int newPos) {
                        return sameRowContent(previous.get(oldPos), next.get(newPos));
                    }
                });
                mainHandler.post(() -> {
                    if (submitGeneration.get() != generation) return;
                    items.clear();
                    items.addAll(next);
                    diff.dispatchUpdatesTo(this);
                });
            });
        } catch (RejectedExecutionException e) {
            // Executor shut down with the host: apply synchronously rather
            // than silently keeping a stale list.
            if (submitGeneration.get() == generation) {
                items.clear();
                items.addAll(next);
                notifyDataSetChanged();
            }
        }
    }

    private ExecutorService ensureDiffExecutor() {
        ExecutorService executor = diffExecutor;
        if (executor != null && !executor.isShutdown()) return executor;
        synchronized (diffExecutorLock) {
            executor = diffExecutor;
            if (executor == null || executor.isShutdown()) {
                executor = Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "track-diff");
                    thread.setDaemon(true);
                    return thread;
                });
                diffExecutor = executor;
            }
            return executor;
        }
    }

    /**
     * Stops the diff thread and drops any diff still in flight (the
     * generation bump makes its main-thread apply a no-op). Call from
     * the host activity's onDestroy. Safe to call repeatedly; a later
     * submitList recreates the executor, so reuse cannot break.
     */
    public void shutdown() {
        submitGeneration.incrementAndGet();
        synchronized (diffExecutorLock) {
            ExecutorService executor = diffExecutor;
            diffExecutor = null;
            if (executor != null) executor.shutdownNow();
        }
    }

    private static boolean sameRowContent(Track a, Track b) {
        return Objects.equals(a.getId(), b.getId())
                && Objects.equals(a.getTitle(), b.getTitle())
                && Objects.equals(a.getArtist(), b.getArtist())
                && a.getDurationMs() == b.getDurationMs()
                && Objects.equals(a.getFormat(), b.getFormat())
                && Objects.equals(a.getUri(), b.getUri());
    }

    @Override
    public void onAttachedToRecyclerView(@NonNull RecyclerView rv) {
        super.onAttachedToRecyclerView(rv);
        recyclerView = rv;
    }

    @Override
    public void onDetachedFromRecyclerView(@NonNull RecyclerView rv) {
        if (recyclerView == rv) recyclerView = null;
        super.onDetachedFromRecyclerView(rv);
    }

    /** Payload rebind of visible rows only; off-screen rows rebind on scroll. */
    private void notifyVisibleRangeChanged(String payload) {
        if (items.isEmpty()) return;
        RecyclerView.LayoutManager lm = recyclerView != null
                ? recyclerView.getLayoutManager() : null;
        if (lm instanceof LinearLayoutManager) {
            LinearLayoutManager llm = (LinearLayoutManager) lm;
            int first = llm.findFirstVisibleItemPosition();
            int last = llm.findLastVisibleItemPosition();
            if (first >= 0 && last >= first) {
                first = Math.min(first, items.size() - 1);
                last = Math.min(last, items.size() - 1);
                notifyItemRangeChanged(first, last - first + 1, payload);
                return;
            }
        }
        notifyItemRangeChanged(0, items.size(), payload);
    }

    public void setPlaybackState(String trackId, boolean playing) {
        String oldTrackId = this.currentTrackId;
        boolean oldPlaying = this.isPlaying;
        if (Objects.equals(oldTrackId, trackId) && oldPlaying == playing) {
            return;
        }
        this.currentTrackId = trackId;
        this.isPlaying = playing;

        int oldIdx = findIndexById(oldTrackId);
        int newIdx = findIndexById(trackId);
        if (oldIdx >= 0) {
            notifyItemChanged(oldIdx, PAYLOAD_PLAY_STATE);
        }
        if (newIdx >= 0 && newIdx != oldIdx) {
            notifyItemChanged(newIdx, PAYLOAD_PLAY_STATE);
        }
    }

    public void setThemePalette(NeonPalette palette) {
        NeonPalette next = palette != null ? palette : NeonPalette.DEFAULT;
        if (this.activePalette.primaryNeon == next.primaryNeon
                && this.activePalette.secondaryNeon == next.secondaryNeon
                && this.activePalette.cardGlassStart == next.cardGlassStart) {
            return;
        }
        this.activePalette = next;
        notifyVisibleRangeChanged(PAYLOAD_STYLE);
    }

    public void setUiStyleMode(UiStyleMode mode) {
        UiStyleMode next = mode != null ? mode : UiStyleMode.NEON_WAVE_V2;
        if (this.uiStyleMode == next) return;
        this.uiStyleMode = next;
        notifyVisibleRangeChanged(PAYLOAD_STYLE);
    }

    private int findIndexById(String trackId) {
        if (trackId == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (trackId.equals(items.get(i).getId())) {
                return i;
            }
        }
        return -1;
    }

    @NonNull
    @Override
    public TrackViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_track, parent, false);
        TrackViewHolder holder = new TrackViewHolder(view);
        holder.itemView.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (listener != null && pos >= 0 && pos < items.size()) {
                listener.onTrackClicked(items.get(pos), pos);
            }
        });
        holder.moreButton.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (listener != null && pos >= 0 && pos < items.size()) {
                listener.onTrackMoreClicked(items.get(pos), holder.moreButton);
            }
        });
        holder.deleteButton.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (listener != null && pos >= 0 && pos < items.size()) {
                listener.onTrackDeleteClicked(items.get(pos), pos);
            }
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(
            @NonNull TrackViewHolder holder,
            int position,
            @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            Track track = items.get(position);
            bindStylingOnly(holder, track);
            return;
        }
        onBindViewHolder(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull TrackViewHolder holder, int position) {
        Track track = items.get(position);
        holder.titleText.setText(track.getTitle());
        holder.subtitleText.setText(track.getArtist() + "  •  " + TimeFormatter.formatDuration(track.getDurationMs()));
        holder.formatBadge.setText(track.getFormat());

        bindStylingOnly(holder, track);

        if (!track.getId().equals(holder.boundTrackId)) {
            holder.boundTrackId = track.getId();
            holder.coverArt.setImageResource(R.drawable.img_default_album_art);
            int artPx = Math.round(52 * holder.density);
            repository.loadAlbumArtAsync(track, artPx, (loadedTrackId, bitmap) -> {
                if (loadedTrackId.equals(holder.boundTrackId) && bitmap != null && !bitmap.isRecycled()) {
                    holder.coverArt.setImageBitmap(bitmap);
                }
            });
        }
    }

    private void bindStylingOnly(@NonNull TrackViewHolder holder, @NonNull Track track) {
        boolean isCurrent = track.getId().equals(currentTrackId);
        float density = holder.density;

        if (uiStyleMode == UiStyleMode.RETRO_VINYL) {
            holder.subtitleText.setTextColor(0xFF7A5638);
            holder.formatBadge.setTextColor(0xFF8B4E24);
            holder.moreButton.setColorFilter(0xFF6B492D);
            holder.deleteButton.setColorFilter(0xFFB45309);
            holder.titleText.setTextColor(0xFF2D1B10);
            if (isCurrent) {
                holder.ensureHighlightBg(density);
                holder.highlightBg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                holder.highlightColors[0] = 0xFFFDE5B4;
                holder.highlightColors[1] = 0xFFFDE5B4;
                holder.highlightBg.setColors(holder.highlightColors);
                holder.highlightBg.setStroke(Math.max(1, Math.round(1.2f * density)), 0xFFD99B4E);
                holder.rowContainer.setBackground(holder.highlightBg);
                holder.playIndicator.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_circle_outline);
                holder.playIndicator.setColorFilter(0xFFC25216);
            } else {
                holder.rowContainer.setBackground(null);
                holder.playIndicator.setImageResource(R.drawable.ic_play_circle_outline);
                holder.playIndicator.setColorFilter(0xFF8C6B4B);
            }
        } else if (uiStyleMode == UiStyleMode.LIQUID_GLASS) {
            holder.subtitleText.setTextColor(0xFF4F46E5);
            holder.formatBadge.setTextColor(0xFF6D28D9);
            holder.moreButton.setColorFilter(0xFF4338CA);
            holder.deleteButton.setColorFilter(0xFFE11D48);
            holder.titleText.setTextColor(0xFF1E1B4B);
            if (isCurrent) {
                holder.ensureHighlightBg(density);
                holder.highlightBg.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
                holder.highlightColors[0] = 0xCCB8A9FF;
                holder.highlightColors[1] = 0xCCA5F3FC;
                holder.highlightBg.setColors(holder.highlightColors);
                holder.highlightBg.setStroke(Math.max(1, Math.round(1.2f * density)), 0xEEFFFFFF);
                holder.rowContainer.setBackground(holder.highlightBg);
                holder.playIndicator.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_circle_outline);
                holder.playIndicator.setColorFilter(0xFF6D28D9);
            } else {
                holder.rowContainer.setBackground(null);
                holder.playIndicator.setImageResource(R.drawable.ic_play_circle_outline);
                holder.playIndicator.setColorFilter(0xFF6366F1);
            }
        } else {
            if (cachedTextSecondary == 0) {
                cachedTextSecondary = ContextCompat.getColor(holder.itemView.getContext(), R.color.text_secondary);
                cachedTextPrimary = ContextCompat.getColor(holder.itemView.getContext(), R.color.text_primary);
            }
            holder.subtitleText.setTextColor(cachedTextSecondary);
            holder.formatBadge.setTextColor(activePalette.secondaryNeon);
            holder.moreButton.setColorFilter(cachedTextSecondary);
            holder.deleteButton.setColorFilter(uiStyleMode.isProThemeSkin() ? activePalette.primaryNeon : 0xFFF472B6);
            if (isCurrent) {
                holder.ensureHighlightBg(density);
                int fill = uiStyleMode == UiStyleMode.DARK_MINIMAL
                        ? 0xFF0A0A0D
                        : NeonPalette.withAlpha(activePalette.cardGlassStart, 0xCC);
                holder.highlightColors[0] = fill;
                holder.highlightColors[1] = fill;
                holder.highlightBg.setColors(holder.highlightColors);
                holder.highlightBg.setStroke(
                        Math.max(1, Math.round((uiStyleMode == UiStyleMode.DARK_MINIMAL ? 1.0f : 1.5f) * density)),
                        activePalette.primaryNeon);
                holder.rowContainer.setBackground(holder.highlightBg);
                holder.titleText.setTextColor(activePalette.secondaryNeon);
                holder.playIndicator.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_circle_outline);
                holder.playIndicator.setColorFilter(activePalette.secondaryNeon);
            } else {
                holder.rowContainer.setBackground(null);
                holder.titleText.setTextColor(cachedTextPrimary);
                holder.playIndicator.setImageResource(R.drawable.ic_play_circle_outline);
                holder.playIndicator.clearColorFilter();
            }
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class TrackViewHolder extends RecyclerView.ViewHolder {
        final View rowContainer;
        final ShapeableImageView coverArt;
        final TextView titleText;
        final TextView subtitleText;
        final TextView formatBadge;
        final ImageView playIndicator;
        final ImageButton deleteButton;
        final ImageButton moreButton;
        final float density;
        GradientDrawable highlightBg;
        final int[] highlightColors = new int[2];
        String boundTrackId;

        TrackViewHolder(@NonNull View itemView) {
            super(itemView);
            density = itemView.getResources().getDisplayMetrics().density;
            rowContainer = itemView.findViewById(R.id.track_row_container);
            coverArt = itemView.findViewById(R.id.item_cover_art);
            titleText = itemView.findViewById(R.id.item_title);
            subtitleText = itemView.findViewById(R.id.item_subtitle);
            formatBadge = itemView.findViewById(R.id.item_format_badge);
            playIndicator = itemView.findViewById(R.id.item_play_indicator);
            deleteButton = itemView.findViewById(R.id.item_delete_button);
            moreButton = itemView.findViewById(R.id.item_more_button);
        }

        void ensureHighlightBg(float density) {
            if (highlightBg == null) {
                highlightBg = new GradientDrawable();
                highlightBg.setCornerRadius(14f * density);
            }
        }
    }
}
