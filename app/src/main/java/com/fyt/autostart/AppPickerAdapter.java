package com.fyt.autostart;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class AppPickerAdapter extends RecyclerView.Adapter<AppPickerAdapter.ViewHolder> {

    public static class AppEntry {
        public final String packageName;
        public final String appName;
        public final Drawable icon;
        public final boolean isSystem;

        public AppEntry(String packageName, String appName, Drawable icon, boolean isSystem) {
            this.packageName = packageName;
            this.appName = appName;
            this.icon = icon;
            this.isSystem = isSystem;
        }
    }

    public interface OnAppSelectedListener {
        void onAppSelected(AppEntry entry);
    }

    public interface OnFilterCountChangedListener {
        void onFilterCountChanged(int count);
    }

    private final Context context;
    private final List<AppEntry> allApps;
    private final List<AppEntry> filteredApps = new ArrayList<>();
    private final Set<String> addedPackages;
    private final OnAppSelectedListener listener;
    private OnFilterCountChangedListener countListener;

    private String currentQuery = "";
    private boolean showSystemApps = false;

    public AppPickerAdapter(Context context, List<AppEntry> allApps,
                            Set<String> addedPackages, OnAppSelectedListener listener) {
        this.context = context;
        this.allApps = allApps;
        this.addedPackages = addedPackages;
        this.listener = listener;
        applyFilter();
    }

    public void setOnFilterCountChangedListener(OnFilterCountChangedListener countListener) {
        this.countListener = countListener;
        if (countListener != null) {
            countListener.onFilterCountChanged(filteredApps.size());
        }
    }

    public void setFilter(String query, boolean showSystem) {
        this.currentQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        this.showSystemApps = showSystem;
        applyFilter();
    }

    private void applyFilter() {
        filteredApps.clear();
        for (AppEntry entry : allApps) {
            if (!showSystemApps && entry.isSystem) {
                continue;
            }
            if (!currentQuery.isEmpty()) {
                boolean matchName = entry.appName.toLowerCase(Locale.ROOT).contains(currentQuery);
                boolean matchPkg = entry.packageName.toLowerCase(Locale.ROOT).contains(currentQuery);
                if (!matchName && !matchPkg) {
                    continue;
                }
            }
            filteredApps.add(entry);
        }
        notifyDataSetChanged();
        if (countListener != null) {
            countListener.onFilterCountChanged(filteredApps.size());
        }
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_picker_app, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        AppEntry entry = filteredApps.get(position);
        holder.ivIcon.setImageDrawable(entry.icon);
        holder.tvName.setText(entry.appName);
        holder.tvPkg.setText(entry.packageName);

        boolean alreadyAdded = addedPackages.contains(entry.packageName);
        if (alreadyAdded) {
            holder.tvAdded.setText("已加入");
            holder.tvAdded.setTextColor(ContextCompat.getColor(context, R.color.status_success));
        } else {
            holder.tvAdded.setText("加入");
            holder.tvAdded.setTextColor(ContextCompat.getColor(context, R.color.md_primary));
        }

        holder.itemView.setOnClickListener(v -> {
            if (!addedPackages.contains(entry.packageName)) {
                addedPackages.add(entry.packageName);
                int pos = holder.getBindingAdapterPosition();
                if (pos != RecyclerView.NO_POSITION) {
                    notifyItemChanged(pos);
                }
                listener.onAppSelected(entry);
            }
        });
    }

    @Override
    public int getItemCount() {
        return filteredApps.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView ivIcon;
        final TextView tvName;
        final TextView tvPkg;
        final TextView tvAdded;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            ivIcon = itemView.findViewById(R.id.ivPickerIcon);
            tvName = itemView.findViewById(R.id.tvPickerName);
            tvPkg = itemView.findViewById(R.id.tvPickerPkg);
            tvAdded = itemView.findViewById(R.id.tvPickerAdded);
        }
    }
}
