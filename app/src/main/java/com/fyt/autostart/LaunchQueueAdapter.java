package com.fyt.autostart;

import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;

public class LaunchQueueAdapter extends RecyclerView.Adapter<LaunchQueueAdapter.ViewHolder> {

    public interface QueueChangeListener {
        void onQueueChanged();
        void onEditItem(int position);
    }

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

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        LaunchItem item = items.get(position);
        holder.tvOrder.setText(String.valueOf(position + 1));
        holder.tvAppName.setText(item.getDisplayTitle());
        holder.tvPackageName.setText(item.getDisplaySubtitle());
        holder.tvDelaySeconds.setText(item.getDelaySeconds() + " 秒");

        bindItemIcon(holder.ivAppIcon, item);

        holder.btnMoveUp.setEnabled(position > 0);
        holder.btnMoveUp.setAlpha(position > 0 ? 1.0f : 0.35f);
        holder.btnMoveDown.setEnabled(position < items.size() - 1);
        holder.btnMoveDown.setAlpha(position < items.size() - 1 ? 1.0f : 0.35f);

        holder.btnDelayMinus.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                LaunchItem target = items.get(pos);
                target.setDelaySeconds(target.getDelaySeconds() - 1);
                notifyItemChanged(pos);
                listener.onQueueChanged();
            }
        });

        holder.btnDelayPlus.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                LaunchItem target = items.get(pos);
                target.setDelaySeconds(target.getDelaySeconds() + 1);
                notifyItemChanged(pos);
                listener.onQueueChanged();
            }
        });

        holder.tvDelaySeconds.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                showDelayInputDialog(pos);
            }
        });

        holder.btnEdit.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                listener.onEditItem(pos);
            }
        });

        holder.btnMoveUp.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos > 0) {
                Collections.swap(items, pos, pos - 1);
                notifyItemMoved(pos, pos - 1);
                notifyItemRangeChanged(pos - 1, 2);
                listener.onQueueChanged();
            }
        });

        holder.btnMoveDown.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && pos < items.size() - 1) {
                Collections.swap(items, pos, pos + 1);
                notifyItemMoved(pos, pos + 1);
                notifyItemRangeChanged(pos, 2);
                listener.onQueueChanged();
            }
        });

        holder.btnRemove.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                items.remove(pos);
                notifyItemRemoved(pos);
                notifyItemRangeChanged(pos, items.size() - pos);
                listener.onQueueChanged();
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

    private void showDelayInputDialog(int position) {
        LaunchItem item = items.get(position);
        EditText input = new EditText(context);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(item.getDelaySeconds()));
        input.setSelection(input.getText().length());

        new AlertDialog.Builder(context)
                .setTitle("設定「" + item.getDisplayTitle() + "」延遲秒數")
                .setView(input)
                .setPositiveButton("確定", (dialog, which) -> {
                    try {
                        int sec = Integer.parseInt(input.getText().toString().trim());
                        item.setDelaySeconds(sec);
                        notifyItemChanged(position);
                        listener.onQueueChanged();
                    } catch (NumberFormatException ignored) {
                    }
                })
                .setNegativeButton("取消", null)
                .show();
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
        final TextView tvOrder;
        final ImageView ivAppIcon;
        final TextView tvAppName;
        final TextView tvPackageName;
        final Button btnDelayMinus;
        final TextView tvDelaySeconds;
        final Button btnDelayPlus;
        final Button btnEdit;
        final Button btnMoveUp;
        final Button btnMoveDown;
        final Button btnRemove;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvOrder = itemView.findViewById(R.id.tvOrder);
            ivAppIcon = itemView.findViewById(R.id.ivAppIcon);
            tvAppName = itemView.findViewById(R.id.tvAppName);
            tvPackageName = itemView.findViewById(R.id.tvPackageName);
            btnDelayMinus = itemView.findViewById(R.id.btnDelayMinus);
            tvDelaySeconds = itemView.findViewById(R.id.tvDelaySeconds);
            btnDelayPlus = itemView.findViewById(R.id.btnDelayPlus);
            btnEdit = itemView.findViewById(R.id.btnEdit);
            btnMoveUp = itemView.findViewById(R.id.btnMoveUp);
            btnMoveDown = itemView.findViewById(R.id.btnMoveDown);
            btnRemove = itemView.findViewById(R.id.btnRemove);
        }
    }
}
