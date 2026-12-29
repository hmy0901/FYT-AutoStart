package com.fyt.autostart;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.util.Collections;
import java.util.List;

public class LaunchQueueAdapter extends RecyclerView.Adapter<LaunchQueueAdapter.ViewHolder> {

    public interface QueueChangeListener {
        void onQueueChanged();
        void onEditItem(int position);
        void onToggleItemEnabled(int position, boolean enabled);
        void onStartDrag(RecyclerView.ViewHolder viewHolder);
    }

    private static final float DISABLED_CONTENT_ALPHA = 0.55f;

    private final Context context;
    private final List<LaunchItem> items;
    private final QueueChangeListener listener;
    private final PackageManager pm;

    public LaunchQueueAdapter(Context context, List<LaunchItem> items, QueueChangeListener listener) {
        this.context = context;
        this.items = items;
        this.listener = listener;
        this.pm = context.getPackageManager();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_launch_app, parent, false);
        return new ViewHolder(view);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LaunchItem item = items.get(position);
        boolean enabled = item.isEnabled();
        String title = (position + 1) + ". " + item.getDisplayTitle();
        holder.tvAppName.setText(title);

        String waitText = context.getString(R.string.wait_before_launch_seconds, item.getDelaySeconds());
        StringBuilder meta = new StringBuilder(waitText);
        if (LaunchItem.TYPE_APP.equals(item.getType())) {
            if (item.isRecreateTask()) {
                meta.append(" · ").append(context.getString(R.string.item_badge_recreate_task));
            }
        } else {
            meta.append(" · ").append(item.getDisplaySubtitle());
        }
        if (!enabled) {
            meta.append(" · ").append(context.getString(R.string.item_badge_disabled));
        }
        holder.tvMetaLine.setText(meta.toString());

        bindItemIcon(holder.ivAppIcon, item);

        // Visually soften disabled items while preserving clear readability & edit/drag affordances
        float contentAlpha = enabled ? 1.0f : DISABLED_CONTENT_ALPHA;
        holder.ivAppIcon.setAlpha(contentAlpha);
        holder.tvAppName.setAlpha(contentAlpha);
        holder.tvMetaLine.setAlpha(enabled ? 1.0f : 0.78f);

        holder.ivDragHandle.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                listener.onStartDrag(holder);
            }
            return false;
        });

        holder.btnEdit.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                listener.onEditItem(pos);
            }
        });

        holder.switchItemEnabled.setOnCheckedChangeListener(null);
        holder.switchItemEnabled.setChecked(enabled);
        holder.switchItemEnabled.setContentDescription(
                context.getString(R.string.cd_toggle_item_enabled, item.getDisplayTitle()));
        holder.switchItemEnabled.setOnCheckedChangeListener((buttonView, isChecked) -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                listener.onToggleItemEnabled(pos, isChecked);
            }
        });
    }

    private void bindItemIcon(ImageView ivIcon, LaunchItem item) {
        switch (item.getType()) {
            case LaunchItem.TYPE_VOLUME:
                ivIcon.setImageResource(R.drawable.ic_action_volume);
                break;
            case LaunchItem.TYPE_MEDIA_KEY:
                ivIcon.setImageResource(R.drawable.ic_action_media);
                break;
            case LaunchItem.TYPE_PLAYLIST_SEARCH:
                if (!item.getTargetPackage().isEmpty()) {
                    try {
                        Drawable icon = pm.getApplicationIcon(item.getTargetPackage());
                        ivIcon.setImageDrawable(icon);
                        return;
                    } catch (PackageManager.NameNotFoundException ignored) {
                    }
                }
                ivIcon.setImageResource(R.drawable.ic_action_playlist);
                break;
            case LaunchItem.TYPE_APP:
            default:
                try {
                    Drawable icon = pm.getApplicationIcon(item.getPackageName());
                    ivIcon.setImageDrawable(icon);
                } catch (PackageManager.NameNotFoundException e) {
                    ivIcon.setImageResource(android.R.drawable.sym_def_app_icon);
                }
                break;
        }
    }

    public void onItemMove(int fromPosition, int toPosition) {
        if (fromPosition < toPosition) {
            for (int i = fromPosition; i < toPosition; i++) {
                Collections.swap(items, i, i + 1);
            }
        } else {
            for (int i = fromPosition; i > toPosition; i--) {
                Collections.swap(items, i, i - 1);
            }
        }
        notifyItemMoved(fromPosition, toPosition);
    }

    public void refreshOrderBadges() {
        notifyItemRangeChanged(0, items.size());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivDragHandle;
        final ImageView ivAppIcon;
        final TextView tvAppName;
        final TextView tvMetaLine;
        final MaterialButton btnEdit;
        final MaterialSwitch switchItemEnabled;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivDragHandle = itemView.findViewById(R.id.ivDragHandle);
            ivAppIcon = itemView.findViewById(R.id.ivAppIcon);
            tvAppName = itemView.findViewById(R.id.tvAppName);
            tvMetaLine = itemView.findViewById(R.id.tvMetaLine);
            btnEdit = itemView.findViewById(R.id.btnEdit);
            switchItemEnabled = itemView.findViewById(R.id.switchItemEnabled);
        }
    }
}
