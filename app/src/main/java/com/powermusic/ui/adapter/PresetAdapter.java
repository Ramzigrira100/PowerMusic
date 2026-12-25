package com.powermusic.ui.adapter;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.powermusic.R;
import com.powermusic.model.EqPreset;
import com.powermusic.ui.theme.DynamicThemeRenderer;
import com.powermusic.ui.theme.NeonPalette;
import java.util.Arrays;
import java.util.List;

public class PresetAdapter extends RecyclerView.Adapter<PresetAdapter.PresetViewHolder> {
    private static final String PAYLOAD_SELECTION = "payload_selection";
    private static final String PAYLOAD_STYLE = "payload_style";

    public interface OnPresetClickListener {
        void onPresetSelected(EqPreset preset);
    }

    private final List<EqPreset> presets = Arrays.asList(EqPreset.values());
    private final OnPresetClickListener listener;
    private EqPreset selectedPreset = EqPreset.ELECTRONIC;
    private NeonPalette activePalette = NeonPalette.DEFAULT;
    private com.powermusic.ui.theme.UiStyleMode uiStyleMode = com.powermusic.ui.theme.UiStyleMode.NEON_WAVE_V2;
    private RecyclerView recyclerView;

    public PresetAdapter(OnPresetClickListener listener) {
        this.listener = listener;
    }

    public void setSelectedPreset(EqPreset preset) {
        if (preset == null || this.selectedPreset == preset) return;
        int oldPos = presets.indexOf(this.selectedPreset);
        int newPos = presets.indexOf(preset);
        this.selectedPreset = preset;
        if (oldPos >= 0) notifyItemChanged(oldPos, PAYLOAD_SELECTION);
        if (newPos >= 0) notifyItemChanged(newPos, PAYLOAD_SELECTION);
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

    public void setUiStyleMode(com.powermusic.ui.theme.UiStyleMode mode) {
        com.powermusic.ui.theme.UiStyleMode next = mode != null ? mode : com.powermusic.ui.theme.UiStyleMode.NEON_WAVE_V2;
        if (this.uiStyleMode == next) return;
        this.uiStyleMode = next;
        notifyVisibleRangeChanged(PAYLOAD_STYLE);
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

    /** Payload rebind of visible tiles only; off-screen tiles rebind on scroll. */
    private void notifyVisibleRangeChanged(String payload) {
        if (presets.isEmpty()) return;
        RecyclerView.LayoutManager lm = recyclerView != null
                ? recyclerView.getLayoutManager() : null;
        if (lm instanceof LinearLayoutManager) {
            LinearLayoutManager llm = (LinearLayoutManager) lm;
            int first = llm.findFirstVisibleItemPosition();
            int last = llm.findLastVisibleItemPosition();
            if (first >= 0 && last >= first) {
                first = Math.min(first, presets.size() - 1);
                last = Math.min(last, presets.size() - 1);
                notifyItemRangeChanged(first, last - first + 1, payload);
                return;
            }
        }
        notifyItemRangeChanged(0, presets.size(), payload);
    }

    @NonNull
    @Override
    public PresetViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_eq_preset, parent, false);
        return new PresetViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull PresetViewHolder holder,
            int position,
            @NonNull java.util.List<Object> payloads) {
        if (!payloads.isEmpty()) {
            // Selection/style payload: icon and label are unchanged.
            bindStyleOnly(holder, presets.get(position));
            return;
        }
        onBindViewHolder(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull PresetViewHolder holder, int position) {
        EqPreset preset = presets.get(position);
        holder.iconView.setImageResource(preset.getIconRes());
        holder.labelView.setText(preset.getTitleRes());
        bindStyleOnly(holder, preset);
    }

    private void bindStyleOnly(@NonNull PresetViewHolder holder, EqPreset preset) {
        boolean isSelected = preset == selectedPreset;
        float density = holder.itemView.getResources().getDisplayMetrics().density;

        if (uiStyleMode == com.powermusic.ui.theme.UiStyleMode.RETRO_VINYL) {
            android.graphics.drawable.GradientDrawable bg = holder.cachedStyleBg;
            bg.setCornerRadius(14f * density);
            bg.setDither(true);
            if (isSelected) {
                bg.setColor(0xFFFDE5B4);
                bg.setStroke(Math.max(1, Math.round(1.5f * density)), 0xFFC25216);
                holder.iconView.setColorFilter(0xFFC25216);
                holder.labelView.setTextColor(0xFF2D1B10);
            } else {
                bg.setColor(0xFFF3E4C8);
                bg.setStroke(Math.max(1, Math.round(1f * density)), 0xFFD9BE91);
                holder.iconView.setColorFilter(0xFF7A5638);
                holder.labelView.setTextColor(0xFF5A371E);
            }
            if (holder.tileRoot.getBackground() != bg) {
                holder.tileRoot.setBackground(bg);
            } else {
                holder.tileRoot.invalidate();
            }
        } else if (uiStyleMode == com.powermusic.ui.theme.UiStyleMode.LIQUID_GLASS) {
            android.graphics.drawable.GradientDrawable bg = holder.cachedStyleBg;
            bg.setCornerRadius(14f * density);
            bg.setDither(true);
            if (isSelected) {
                bg.setColor(0xDDEDE9FE);
                bg.setStroke(Math.max(1, Math.round(1.5f * density)), 0xFF7C3AED);
                holder.iconView.setColorFilter(0xFF6D28D9);
                holder.labelView.setTextColor(0xFF1E1B4B);
            } else {
                bg.setColor(0xAAFFFFFF);
                bg.setStroke(Math.max(1, Math.round(1f * density)), 0xCCFFFFFF);
                holder.iconView.setColorFilter(0xFF4F46E5);
                holder.labelView.setTextColor(0xFF312E81);
            }
            if (holder.tileRoot.getBackground() != bg) {
                holder.tileRoot.setBackground(bg);
            } else {
                holder.tileRoot.invalidate();
            }
        } else if (uiStyleMode != null && uiStyleMode.isProThemeSkin()) {
            android.graphics.drawable.GradientDrawable bg = holder.cachedStyleBg;
            bg.setCornerRadius(14f * density);
            bg.setDither(true);
            NeonPalette pal = uiStyleMode.getSignaturePalette();
            if (isSelected) {
                int selFill = uiStyleMode == com.powermusic.ui.theme.UiStyleMode.DARK_MINIMAL
                        ? 0xFF141418
                        : com.powermusic.ui.theme.NeonPalette.withAlpha(pal.primaryNeon, 0x36);
                bg.setColor(selFill);
                bg.setStroke(Math.max(1, Math.round(1.4f * density)), pal.primaryNeon);
                holder.iconView.setColorFilter(pal.secondaryNeon);
                holder.labelView.setTextColor(0xFFFFFFFF);
            } else {
                bg.setColor(uiStyleMode == com.powermusic.ui.theme.UiStyleMode.DARK_MINIMAL ? 0xFF050507 : pal.subCardFill);
                bg.setStroke(Math.max(1, Math.round(0.95f * density)),
                        uiStyleMode == com.powermusic.ui.theme.UiStyleMode.DARK_MINIMAL ? 0x44E2E8F0 : pal.subCardStroke);
                holder.iconView.setColorFilter(pal.tertiaryGlow);
                holder.labelView.setTextColor(0xFFCBD5E1);
            }
            if (holder.tileRoot.getBackground() != bg) {
                holder.tileRoot.setBackground(bg);
            } else {
                holder.tileRoot.invalidate();
            }
        } else {
            if (isSelected) {
                DynamicThemeRenderer.applySelectedTileBackground(holder.tileRoot, activePalette, density, 14f);
                holder.iconView.setColorFilter(0xFFFFFFFF);
            } else {
                holder.tileRoot.setBackgroundResource(R.drawable.bg_preset_tile_normal);
                holder.iconView.clearColorFilter();
            }
            holder.labelView.setTextColor(isSelected
                    ? 0xFFFFFFFF
                    : ContextCompat.getColor(holder.itemView.getContext(), R.color.text_secondary));
        }
    }

    @Override
    public int getItemCount() {
        return presets.size();
    }

    class PresetViewHolder extends RecyclerView.ViewHolder {
        final View tileRoot;
        final ImageView iconView;
        final TextView labelView;
        final android.graphics.drawable.GradientDrawable cachedStyleBg = new android.graphics.drawable.GradientDrawable();

        PresetViewHolder(@NonNull View itemView) {
            super(itemView);
            tileRoot = itemView.findViewById(R.id.preset_tile_root);
            iconView = itemView.findViewById(R.id.preset_icon);
            labelView = itemView.findViewById(R.id.preset_label);
            itemView.setOnClickListener(v -> {
                int pos = getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION && listener != null) {
                    listener.onPresetSelected(presets.get(pos));
                }
            });
        }
    }
}
