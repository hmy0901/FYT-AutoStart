package com.fyt.autostart;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;

public class WifiSsidAdapter extends RecyclerView.Adapter<WifiSsidAdapter.ViewHolder> {

    public interface OnWifiListChangedListener {
        void onWifiListChanged();
    }

    private final Context context;
    private final List<String> ssids;
    private final OnWifiListChangedListener listener;

    public WifiSsidAdapter(Context context, List<String> ssids, OnWifiListChangedListener listener) {
        this.context = context;
        this.ssids = ssids;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(context).inflate(R.layout.item_wifi_ssid, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        String ssid = ssids.get(position);
        holder.tvPriority.setText(String.valueOf(position + 1));
        holder.tvSsid.setText(ssid);

        holder.btnUp.setEnabled(position > 0);
        holder.btnUp.setAlpha(position > 0 ? 1.0f : 0.35f);
        holder.btnDown.setEnabled(position < ssids.size() - 1);
        holder.btnDown.setAlpha(position < ssids.size() - 1 ? 1.0f : 0.35f);

        holder.btnUp.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos > 0) {
                Collections.swap(ssids, pos, pos - 1);
                notifyItemMoved(pos, pos - 1);
                notifyItemRangeChanged(pos - 1, 2);
                listener.onWifiListChanged();
            }
        });

        holder.btnDown.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION && pos < ssids.size() - 1) {
                Collections.swap(ssids, pos, pos + 1);
                notifyItemMoved(pos, pos + 1);
                notifyItemRangeChanged(pos, 2);
                listener.onWifiListChanged();
            }
        });

        holder.btnRemove.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                ssids.remove(pos);
                notifyItemRemoved(pos);
                notifyItemRangeChanged(pos, ssids.size() - pos);
                listener.onWifiListChanged();
            }
        });
    }

    @Override
    public int getItemCount() {
        return ssids.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final TextView tvPriority;
        final TextView tvSsid;
        final Button btnUp;
        final Button btnDown;
        final Button btnRemove;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            tvPriority = itemView.findViewById(R.id.tvWifiPriority);
            tvSsid = itemView.findViewById(R.id.tvWifiSsid);
            btnUp = itemView.findViewById(R.id.btnWifiUp);
            btnDown = itemView.findViewById(R.id.btnWifiDown);
            btnRemove = itemView.findViewById(R.id.btnWifiRemove);
        }
    }
}
