package com.fyt.autostart;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONObject;

public class LaunchManagerFragment extends Fragment {

    private View scrollSinglePane;
    private LinearLayout singlePaneContainer;
    private View twoPaneContainer;
    private LinearLayout leftPaneContainer;
    private LinearLayout rightPaneContainer;

    private View sectionStatusCard;
    private View sectionQueueCard;
    private View sectionCleanupCard;

    private ImageView ivHeroStatusIcon;
    private TextView tvHeroStatusTitle;
    private TextView tvHeroStatusSubtitle;
    private MaterialSwitch switchAutoStart;
    private MaterialButton btnRunLaunchTest;
    private MaterialButton btnCancelRunning;
    private View layoutHeroActions;
    private View cardPermAttention;
    private TextView tvPermAttentionText;
    private View cardCheckpointRecovery;
    private TextView tvCheckpointRecoveryText;
    private MaterialButton btnResumeCheckpoint;
    private MaterialButton btnDismissCheckpoint;

    private TextView tvQueueTitle;
    private RecyclerView rvLaunchQueue;
    private View layoutEmptyQueue;

    private MaterialSwitch switchPreLaunchCleanup;
    private TextView tvCleanupModeSummary;
    private ImageView ivCleanupStatusIcon;
    private TextView tvCleanupCapabilityText;
    private MaterialButton btnTestCleanupNow;
    private MaterialButton btnFytOemDiagnostics;
    private TextView tvLastCleanupSummary;

    private final List<LaunchItem> launchQueue = new ArrayList<>();
    private LaunchQueueAdapter queueAdapter;
    private ItemTouchHelper itemTouchHelper;
    private BottomSheetDialog activeBottomSheet;

    private ActivityResultLauncher<String> exportDiagLauncher;
    private ActivityResultLauncher<String> exportFytDiagJsonLauncher;
    private ActivityResultLauncher<String> exportFytDiagTxtLauncher;
    private RecentsAccessibilityGateway.Subscription a11yHealthSubscription;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        exportDiagLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/plain"),
                uri -> {
                    if (uri != null) writeDiagnosticsToUri(uri);
                });
        exportFytDiagJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                uri -> {
                    if (uri != null) writeFytDiagnosticSessionToUri(uri, true);
                });
        exportFytDiagTxtLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("text/plain"),
                uri -> {
                    if (uri != null) writeFytDiagnosticSessionToUri(uri, false);
                });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_launch_manager, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        scrollSinglePane = view.findViewById(R.id.scrollSinglePane);
        singlePaneContainer = view.findViewById(R.id.singlePaneContainer);
        twoPaneContainer = view.findViewById(R.id.twoPaneContainer);
        leftPaneContainer = view.findViewById(R.id.leftPaneContainer);
        rightPaneContainer = view.findViewById(R.id.rightPaneContainer);

        sectionStatusCard = view.findViewById(R.id.sectionStatusCard);
        sectionQueueCard = view.findViewById(R.id.sectionQueueCard);
        sectionCleanupCard = view.findViewById(R.id.sectionCleanupCard);

        ivHeroStatusIcon = view.findViewById(R.id.ivHeroStatusIcon);
        tvHeroStatusTitle = view.findViewById(R.id.tvHeroStatusTitle);
        tvHeroStatusSubtitle = view.findViewById(R.id.tvHeroStatusSubtitle);
        switchAutoStart = view.findViewById(R.id.switchAutoStart);
        btnRunLaunchTest = view.findViewById(R.id.btnRunLaunchTest);
        btnCancelRunning = view.findViewById(R.id.btnCancelRunning);
        layoutHeroActions = view.findViewById(R.id.layoutHeroActions);
        cardPermAttention = view.findViewById(R.id.cardPermAttention);
        tvPermAttentionText = view.findViewById(R.id.tvPermAttentionText);
        cardCheckpointRecovery = view.findViewById(R.id.cardCheckpointRecovery);
        tvCheckpointRecoveryText = view.findViewById(R.id.tvCheckpointRecoveryText);
        btnResumeCheckpoint = view.findViewById(R.id.btnResumeCheckpoint);
        btnDismissCheckpoint = view.findViewById(R.id.btnDismissCheckpoint);

        tvQueueTitle = view.findViewById(R.id.tvQueueTitle);
        rvLaunchQueue = view.findViewById(R.id.rvLaunchQueue);
        layoutEmptyQueue = view.findViewById(R.id.layoutEmptyQueue);

        switchPreLaunchCleanup = view.findViewById(R.id.switchPreLaunchCleanup);
        tvCleanupModeSummary = view.findViewById(R.id.tvCleanupModeSummary);
        ivCleanupStatusIcon = view.findViewById(R.id.ivCleanupStatusIcon);
        tvCleanupCapabilityText = view.findViewById(R.id.tvCleanupCapabilityText);
        btnTestCleanupNow = view.findViewById(R.id.btnTestCleanupNow);
        btnFytOemDiagnostics = view.findViewById(R.id.btnFytOemDiagnostics);
        tvLastCleanupSummary = view.findViewById(R.id.tvLastCleanupSummary);

        applyResponsiveLayout(getResources().getConfiguration());
        setupQueue(view.getContext());
        setupListeners(view);
    }

    @Override
    public void onViewStateRestored(@Nullable Bundle savedInstanceState) {
        super.onViewStateRestored(savedInstanceState);
        reloadFromPrefs();
    }

    @Override
    public void onDestroyView() {
        if (activeBottomSheet != null) {
            if (activeBottomSheet.isShowing()) {
                activeBottomSheet.dismiss();
            }
            activeBottomSheet = null;
        }
        super.onDestroyView();
    }

    @Override
    public void onStart() {
        super.onStart();
        Context ctx = getContext();
        if (ctx != null) {
            RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
            if (gw != null) {
                a11yHealthSubscription = gw.observe(health -> {
                    if (getActivity() != null && isAdded()) {
                        getActivity().runOnUiThread(this::refreshDynamicState);
                    }
                });
            }
        }
    }

    @Override
    public void onStop() {
        if (a11yHealthSubscription != null) {
            a11yHealthSubscription.unsubscribe();
            a11yHealthSubscription = null;
        }
        super.onStop();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshDynamicState();
    }

    public void applyResponsiveLayout(Configuration config) {
        if (singlePaneContainer == null || leftPaneContainer == null || rightPaneContainer == null) {
            return;
        }
        // Use two-column Automotive layout whenever screenWidthDp >= 720 (covers 800x480, 1024x600, 1280x720, tablets)
        boolean twoPane = config.screenWidthDp >= 720;

        detachFromParent(sectionStatusCard);
        detachFromParent(sectionQueueCard);
        detachFromParent(sectionCleanupCard);

        if (twoPane) {
            scrollSinglePane.setVisibility(View.GONE);
            twoPaneContainer.setVisibility(View.VISIBLE);
            leftPaneContainer.addView(sectionQueueCard);
            rightPaneContainer.addView(sectionStatusCard);
            rightPaneContainer.addView(sectionCleanupCard);
            // In wide Automotive layout, top bar already hosts the primary Run Test CTA;
            // hide duplicate inline Run Test button to eliminate redundancy & save vertical space.
            if (btnRunLaunchTest != null) {
                btnRunLaunchTest.setVisibility(View.GONE);
            }
            if (layoutHeroActions != null) {
                boolean anyVisible = btnCancelRunning != null && btnCancelRunning.getVisibility() == View.VISIBLE;
                layoutHeroActions.setVisibility(anyVisible ? View.VISIBLE : View.GONE);
            }
        } else {
            twoPaneContainer.setVisibility(View.GONE);
            scrollSinglePane.setVisibility(View.VISIBLE);
            singlePaneContainer.addView(sectionStatusCard);
            singlePaneContainer.addView(sectionQueueCard);
            singlePaneContainer.addView(sectionCleanupCard);
            if (btnRunLaunchTest != null) {
                btnRunLaunchTest.setVisibility(View.VISIBLE);
            }
            if (layoutHeroActions != null) {
                layoutHeroActions.setVisibility(View.VISIBLE);
            }
        }
    }

    private static void detachFromParent(View view) {
        if (view != null && view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
    }

    public void reloadFromPrefs() {
        Context ctx = getContext();
        if (ctx == null || switchAutoStart == null) return;

        switchAutoStart.setOnCheckedChangeListener(null);
        switchPreLaunchCleanup.setOnCheckedChangeListener(null);

        switchAutoStart.setChecked(PrefsManager.isAutoStartEnabled(ctx));
        switchPreLaunchCleanup.setChecked(PrefsManager.isPreLaunchCleanupEnabled(ctx));

        switchAutoStart.setOnCheckedChangeListener((b, checked) -> {
            notifyUserInteracted();
            PrefsManager.setAutoStartEnabled(ctx, checked);
            refreshDynamicState();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).refreshTopBarState();
            }
        });

        switchPreLaunchCleanup.setOnCheckedChangeListener((b, checked) -> {
            notifyUserInteracted();
            PrefsManager.setPreLaunchCleanupEnabled(ctx, checked);
            refreshDynamicState();
        });

        launchQueue.clear();
        launchQueue.addAll(PrefsManager.getLaunchQueue(ctx));
        if (queueAdapter != null) {
            queueAdapter.notifyDataSetChanged();
        }
        updateQueueHeaderAndEmptyState();
        refreshDynamicState();
    }

    public void refreshDynamicState() {
        Context ctx = getContext();
        if (ctx == null || tvHeroStatusTitle == null) return;

        boolean autoEnabled = PrefsManager.isAutoStartEnabled(ctx);
        boolean seqRunning = SequentialLaunchService.isSequenceRunning();
        boolean cleanupRunning = SequentialLaunchService.isCleanupRunning();

        if (seqRunning || cleanupRunning) {
            ivHeroStatusIcon.setImageResource(R.drawable.ic_play_arrow);
            ivHeroStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.md_primary));
            tvHeroStatusTitle.setText(cleanupRunning ? "背景清理執行中" : "啟動序列執行中");
            String live = SequentialLaunchService.getCurrentStatusText();
            tvHeroStatusSubtitle.setText(live.isEmpty() ? launchQueue.size() + " 個項目・進行中" : live);
            btnCancelRunning.setVisibility(View.VISIBLE);
            if (layoutHeroActions != null) layoutHeroActions.setVisibility(View.VISIBLE);
            btnTestCleanupNow.setText(cleanupRunning ? "清理中..." : "測試清理");
            btnTestCleanupNow.setEnabled(!cleanupRunning && !seqRunning);
        } else if (autoEnabled) {
            ivHeroStatusIcon.setImageResource(R.drawable.ic_check_circle);
            ivHeroStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.status_success));
            tvHeroStatusTitle.setText("自動啟動已就緒");
            tvHeroStatusSubtitle.setText(launchQueue.size() + " 個項目・開機後依序執行");
            btnCancelRunning.setVisibility(View.GONE);
            if (layoutHeroActions != null) {
                layoutHeroActions.setVisibility(btnRunLaunchTest.getVisibility());
            }
            btnTestCleanupNow.setText("測試清理");
            btnTestCleanupNow.setEnabled(true);
        } else {
            ivHeroStatusIcon.setImageResource(R.drawable.ic_warning);
            ivHeroStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.md_on_surface_variant));
            tvHeroStatusTitle.setText("自動啟動已停用");
            tvHeroStatusSubtitle.setText(launchQueue.size() + " 個項目・僅支援手動測試");
            btnCancelRunning.setVisibility(View.GONE);
            if (layoutHeroActions != null) {
                layoutHeroActions.setVisibility(btnRunLaunchTest.getVisibility());
            }
            btnTestCleanupNow.setText("測試清理");
            btnTestCleanupNow.setEnabled(true);
        }

        // Check core required permissions (Overlay & Battery optimization)
        boolean overlayOk = Settings.canDrawOverlays(ctx);
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        boolean batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(ctx.getPackageName());
        if (!overlayOk || !batteryOk) {
            cardPermAttention.setVisibility(View.VISIBLE);
            List<String> missing = new ArrayList<>();
            if (!overlayOk) missing.add("懸浮窗");
            if (!batteryOk) missing.add("忽略電池最佳化");
            tvPermAttentionText.setText("建議開啟必要權限：" + joinStrings(missing, "、") + "（點擊前往設定）");
        } else {
            cardPermAttention.setVisibility(View.GONE);
        }

        // Check persistent sequence checkpoint (never auto-replays cleanup; waits for user choice)
        if (cardCheckpointRecovery != null && tvCheckpointRecoveryText != null) {
            LaunchSequenceCheckpoint.Checkpoint cp = LaunchSequenceCheckpoint.load(ctx);
            LaunchSequenceCheckpoint.RecoveryDecision cpDecision = LaunchSequenceCheckpoint.evaluateRecovery(
                    cp,
                    LaunchSequenceCheckpoint.readDeviceBootCount(ctx),
                    LaunchSequenceCheckpoint.computeQueueFingerprint(launchQueue),
                    System.currentTimeMillis(),
                    LaunchSequenceCheckpoint.currentPid(),
                    seqRunning || cleanupRunning,
                    false);
            if (cpDecision.action == LaunchSequenceCheckpoint.RecoveryAction.DISCARD_STALE) {
                LaunchSequenceCheckpoint.clearSync(ctx);
                cardCheckpointRecovery.setVisibility(View.GONE);
            } else if (cp != null
                    && cpDecision.action == LaunchSequenceCheckpoint.RecoveryAction.WAIT_USER_CONFIRMATION
                    && !seqRunning && !cleanupRunning) {
                int remaining = Math.max(0, cp.queueSize - cpDecision.resumeFromIndex);
                String stateLabel = LaunchSequenceCheckpoint.getStateLabel(cp.state);
                tvCheckpointRecoveryText.setText("偵測到上次啟動序列於「" + stateLabel + "」階段中斷（尚餘 "
                        + remaining + "/" + cp.queueSize + " 項）。為避免重複或誤清，不會自動重跑清理。");
                cardCheckpointRecovery.setVisibility(View.VISIBLE);
            } else {
                cardCheckpointRecovery.setVisibility(View.GONE);
            }
        }

        // Refresh Cleanup summary & honest device capability status
        String mode = PrefsManager.getPreLaunchCleanupMode(ctx);
        String scope = PrefsManager.getPreLaunchCleanupScope(ctx);
        int waitSec = PrefsManager.getPreLaunchCleanupWaitSeconds(ctx);
        String scopeLabel = BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY.equals(scope)
                ? "僅啟動清單" : "全部一般背景 App";
        tvCleanupModeSummary.setText(CleanupMode.getDisplayName(mode)
                + "・" + scopeLabel + "・等待 " + waitSec + " 秒");

        CleanupCapabilityEvaluator.ResolutionResult cap =
                CleanupEngine.resolveForDevice(ctx, mode, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST);
        if (cap.hasRunnableBackend()) {
            if (CleanupMode.NATIVE_BG.equals(cap.resolvedBackendId)) {
                ivCleanupStatusIcon.setImageResource(R.drawable.ic_diagnostics);
                ivCleanupStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.md_primary));
                tvCleanupCapabilityText.setText(CleanupMode.getDisplayName(cap.resolvedBackendId)
                        + "・僅系統快取回收\n不會移除最近任務卡片，不等效車機原廠清理");
            } else {
                ivCleanupStatusIcon.setImageResource(R.drawable.ic_check_circle);
                ivCleanupStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.status_success));
                tvCleanupCapabilityText.setText(CleanupMode.getDisplayName(cap.resolvedBackendId)
                        + "・可用\n" + CleanupMode.getActionKindLabel(cap.actionKind));
            }
        } else if (cap.status == CleanupMode.BackendStatus.PERMISSION_REQUIRED
                || cap.status == CleanupMode.BackendStatus.BACKEND_OFFLINE
                || cap.status == CleanupMode.BackendStatus.OEM_INTERFACE_NOT_VERIFIED
                || cap.status == CleanupMode.BackendStatus.SELF_PRESERVATION_UNVERIFIED
                || cap.status == CleanupMode.BackendStatus.UNKNOWN_ROM) {
            ivCleanupStatusIcon.setImageResource(R.drawable.ic_warning);
            ivCleanupStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.status_warning));
            tvCleanupCapabilityText.setText(cap.explanation);
        } else {
            ivCleanupStatusIcon.setImageResource(R.drawable.ic_error);
            ivCleanupStatusIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.status_error));
            tvCleanupCapabilityText.setText(cap.explanation);
        }

        if (btnFytOemDiagnostics != null) {
            btnFytOemDiagnostics.setText(FytDiagnosticManager.hasPendingSession(ctx)
                    ? "繼續 FYT 診斷" : "FYT 原廠診斷");
        }

        CleanupMode.CleanupResult last = PrefsManager.getLastCleanupResult(ctx);
        if (last == null) {
            tvLastCleanupSummary.setText("最近一次清理：尚未執行");
        } else {
            String timeStr = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(last.wallTimeMs));
            tvLastCleanupSummary.setText("最近一次清理（" + timeStr + "）\n"
                    + last.toUiEvidenceLine() + "\n" + last.summaryReason);
        }
    }

    private void setupQueue(Context ctx) {
        queueAdapter = new LaunchQueueAdapter(ctx, launchQueue, new LaunchQueueAdapter.QueueChangeListener() {
            @Override
            public void onQueueChanged() {
                notifyUserInteracted();
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                updateQueueHeaderAndEmptyState();
                refreshDynamicState();
            }

            @Override
            public void onEditItem(int position) {
                notifyUserInteracted();
                showItemEditorSheet(position);
            }

            @Override
            public void onStartDrag(RecyclerView.ViewHolder viewHolder) {
                if (itemTouchHelper != null) {
                    itemTouchHelper.startDrag(viewHolder);
                }
            }
        });

        rvLaunchQueue.setLayoutManager(new LinearLayoutManager(ctx));
        rvLaunchQueue.setAdapter(queueAdapter);

        itemTouchHelper = new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(
                ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0) {
            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView,
                                  @NonNull RecyclerView.ViewHolder viewHolder,
                                  @NonNull RecyclerView.ViewHolder target) {
                int from = viewHolder.getBindingAdapterPosition();
                int to = target.getBindingAdapterPosition();
                if (from != RecyclerView.NO_POSITION && to != RecyclerView.NO_POSITION) {
                    queueAdapter.onItemMove(from, to);
                    return true;
                }
                return false;
            }

            @Override
            public void onSelectedChanged(@Nullable RecyclerView.ViewHolder viewHolder, int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                    notifyUserInteracted();
                    if (rvLaunchQueue.getParent() != null) {
                        rvLaunchQueue.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    triggerHapticFeedback();
                    if (viewHolder != null) {
                        viewHolder.itemView.setAlpha(0.85f);
                    }
                }
            }

            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                viewHolder.itemView.setAlpha(1.0f);
                if (rvLaunchQueue.getParent() != null) {
                    rvLaunchQueue.getParent().requestDisallowInterceptTouchEvent(false);
                }
                queueAdapter.refreshOrderBadges();
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
            }
        });
        itemTouchHelper.attachToRecyclerView(rvLaunchQueue);
    }

    private void setupListeners(View view) {
        btnRunLaunchTest.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).triggerManualLaunchTest();
            }
        });

        btnCancelRunning.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).cancelRunningServiceWork();
            }
        });

        cardPermAttention.setOnClickListener(v -> {
            notifyUserInteracted();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).selectDestination(MainActivity.DEST_SETTINGS);
            }
        });

        if (btnResumeCheckpoint != null) {
            btnResumeCheckpoint.setOnClickListener(v -> {
                notifyUserInteracted();
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).resumeInterruptedCheckpoint();
                }
            });
        }

        if (btnDismissCheckpoint != null) {
            btnDismissCheckpoint.setOnClickListener(v -> {
                notifyUserInteracted();
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).dismissInterruptedCheckpoint();
                }
            });
        }

        view.findViewById(R.id.btnAddQueueItem).setOnClickListener(v -> {
            notifyUserInteracted();
            showAddMenuDialog();
        });

        view.findViewById(R.id.btnCleanupDetail).setOnClickListener(v -> {
            notifyUserInteracted();
            showCleanupDetailSheet();
        });

        btnTestCleanupNow.setOnClickListener(v -> {
            notifyUserInteracted();
            Context ctx = getContext();
            if (ctx == null) return;
            String mode = PrefsManager.getPreLaunchCleanupMode(ctx);
            if (CleanupMode.RECENTS_A11Y.equals(mode) && BackgroundCleanupPolicy.isLikelyCarHeadUnit(ctx)) {
                launchGuidedSingleCardTrial(ctx);
                return;
            }
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).triggerManualCleanupTest(false);
            }
        });

        view.findViewById(R.id.btnViewDiagnostics).setOnClickListener(v -> {
            notifyUserInteracted();
            showDiagnosticLogsDialog();
        });

        if (btnFytOemDiagnostics != null) {
            btnFytOemDiagnostics.setOnClickListener(v -> {
                notifyUserInteracted();
                showFytOemDiagnosticsSheet();
            });
        }
    }

    private void notifyUserInteracted() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).cancelAutoLaunchCountdown();
        }
    }

    private void updateQueueHeaderAndEmptyState() {
        if (tvQueueTitle == null) return;
        tvQueueTitle.setText("啟動順序 (" + launchQueue.size() + ")");
        if (launchQueue.isEmpty()) {
            layoutEmptyQueue.setVisibility(View.VISIBLE);
            rvLaunchQueue.setVisibility(View.GONE);
        } else {
            layoutEmptyQueue.setVisibility(View.GONE);
            rvLaunchQueue.setVisibility(View.VISIBLE);
        }
    }

    private void appendQueueItem(LaunchItem item) {
        Context ctx = getContext();
        if (ctx == null) return;
        launchQueue.add(item);
        PrefsManager.saveLaunchQueue(ctx, launchQueue);
        queueAdapter.notifyItemInserted(launchQueue.size() - 1);
        updateQueueHeaderAndEmptyState();
        refreshDynamicState();
    }

    // region Add & Item Editor BottomSheet

    private void showAddMenuDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        String[] options = new String[]{
                "加入應用程式（App）",
                "設定媒體音量（0% ~ 100%）",
                "媒體播放控制（播放 / 暫停 / 上下首）",
                "播放指定歌單 / 關鍵字"
        };
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("新增啟動項目")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        showAppPickerDialog(-1);
                    } else if (which == 1) {
                        showVolumeConfigDialog(-1, 50);
                    } else if (which == 2) {
                        showMediaKeyConfigDialog(-1, null);
                    } else if (which == 3) {
                        showPlaylistSearchConfigDialog(-1, null);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public void openEditSheetForFirstItem() {
        if (!launchQueue.isEmpty()) {
            showItemEditorSheet(0);
        }
    }

    public void openAppPickerForAdd() {
        showAppPickerDialog(-1);
    }

    private void showItemEditorSheet(int position) {
        Context ctx = getContext();
        if (ctx == null || position < 0 || position >= launchQueue.size()) return;

        final int[] currentPos = new int[]{position};
        final LaunchItem item = launchQueue.get(position);

        dismissActiveBottomSheet();
        BottomSheetDialog sheet = new BottomSheetDialog(ctx);
        activeBottomSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeBottomSheet == sheet) activeBottomSheet = null;
        });
        View sheetView = LayoutInflater.from(ctx).inflate(R.layout.dialog_edit_item, null);
        sheet.setContentView(sheetView);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);

        TextView tvTitle = sheetView.findViewById(R.id.tvSheetTitle);
        TextView tvSubtitle = sheetView.findViewById(R.id.tvSheetSubtitle);
        MaterialButton btnChangeTarget = sheetView.findViewById(R.id.btnChangeTarget);
        MaterialButton btnDelayMinus = sheetView.findViewById(R.id.btnDelayMinus);
        EditText etDelaySeconds = sheetView.findViewById(R.id.etDelaySeconds);
        MaterialButton btnDelayPlus = sheetView.findViewById(R.id.btnDelayPlus);
        MaterialButton btnMoveUp = sheetView.findViewById(R.id.btnMoveUp);
        MaterialButton btnMoveDown = sheetView.findViewById(R.id.btnMoveDown);
        View layoutRecreateTaskRow = sheetView.findViewById(R.id.layoutRecreateTaskRow);
        MaterialSwitch switchRecreateTask = sheetView.findViewById(R.id.switchRecreateTask);
        MaterialButton btnDelete = sheetView.findViewById(R.id.btnDeleteItem);
        MaterialButton btnSave = sheetView.findViewById(R.id.btnSaveItem);

        Runnable refreshHeader = () -> {
            tvTitle.setText(item.getDisplayTitle());
            tvSubtitle.setText(item.getDisplaySubtitle());
            btnMoveUp.setEnabled(currentPos[0] > 0);
            btnMoveDown.setEnabled(currentPos[0] < launchQueue.size() - 1);
        };
        refreshHeader.run();

        etDelaySeconds.setText(String.valueOf(item.getDelaySeconds()));

        boolean isApp = LaunchItem.TYPE_APP.equals(item.getType());
        layoutRecreateTaskRow.setVisibility(isApp ? View.VISIBLE : View.GONE);
        switchRecreateTask.setChecked(item.isRecreateTask());
        btnChangeTarget.setText(isApp ? "更換應用程式" : "編輯動作參數");

        btnChangeTarget.setOnClickListener(v -> {
            sheet.dismiss();
            int pos = currentPos[0];
            if (LaunchItem.TYPE_VOLUME.equals(item.getType())) {
                showVolumeConfigDialog(pos, item.getVolumePercent());
            } else if (LaunchItem.TYPE_MEDIA_KEY.equals(item.getType())) {
                showMediaKeyConfigDialog(pos, item);
            } else if (LaunchItem.TYPE_PLAYLIST_SEARCH.equals(item.getType())) {
                showPlaylistSearchConfigDialog(pos, item);
            } else {
                showAppPickerDialog(pos);
            }
        });

        btnDelayMinus.setOnClickListener(v -> {
            int val = parseDelayInput(etDelaySeconds, item.getDelaySeconds());
            val = Math.max(0, val - 1);
            etDelaySeconds.setText(String.valueOf(val));
        });

        btnDelayPlus.setOnClickListener(v -> {
            int val = parseDelayInput(etDelaySeconds, item.getDelaySeconds());
            val = Math.min(300, val + 1);
            etDelaySeconds.setText(String.valueOf(val));
        });

        btnMoveUp.setOnClickListener(v -> {
            int p = currentPos[0];
            if (p > 0) {
                Collections.swap(launchQueue, p, p - 1);
                currentPos[0] = p - 1;
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                queueAdapter.notifyDataSetChanged();
                refreshHeader.run();
            }
        });

        btnMoveDown.setOnClickListener(v -> {
            int p = currentPos[0];
            if (p < launchQueue.size() - 1) {
                Collections.swap(launchQueue, p, p + 1);
                currentPos[0] = p + 1;
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                queueAdapter.notifyDataSetChanged();
                refreshHeader.run();
            }
        });

        btnDelete.setOnClickListener(v -> {
            int p = currentPos[0];
            if (p >= 0 && p < launchQueue.size()) {
                LaunchItem removed = launchQueue.remove(p);
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                queueAdapter.notifyDataSetChanged();
                updateQueueHeaderAndEmptyState();
                refreshDynamicState();
                sheet.dismiss();

                View root = getView();
                if (root != null) {
                    Snackbar.make(root, "已移除「" + removed.getDisplayTitle() + "」", Snackbar.LENGTH_LONG)
                            .setAction("復原", undoView -> {
                                int insertPos = Math.min(p, launchQueue.size());
                                launchQueue.add(insertPos, removed);
                                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                                queueAdapter.notifyDataSetChanged();
                                updateQueueHeaderAndEmptyState();
                                refreshDynamicState();
                            })
                            .show();
                }
            }
        });

        btnSave.setOnClickListener(v -> {
            item.setDelaySeconds(parseDelayInput(etDelaySeconds, item.getDelaySeconds()));
            if (isApp) {
                item.setRecreateTask(switchRecreateTask.isChecked());
            }
            PrefsManager.saveLaunchQueue(ctx, launchQueue);
            queueAdapter.notifyDataSetChanged();
            refreshDynamicState();
            sheet.dismiss();
        });

        sheet.show();
    }

    private static int parseDelayInput(EditText et, int fallback) {
        try {
            int parsed = Integer.parseInt(et.getText().toString().trim());
            return Math.max(0, Math.min(300, parsed));
        } catch (Exception e) {
            return fallback;
        }
    }

    // endregion

    // region Cleanup Detail BottomSheet

    public void showCleanupDetailSheet() {
        Context ctx = getContext();
        if (ctx == null) return;

        dismissActiveBottomSheet();
        BottomSheetDialog sheet = new BottomSheetDialog(ctx);
        activeBottomSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeBottomSheet == sheet) activeBottomSheet = null;
        });
        View sheetView = LayoutInflater.from(ctx).inflate(R.layout.dialog_cleanup_detail, null);
        sheet.setContentView(sheetView);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);

        RadioGroup rgMode = sheetView.findViewById(R.id.rgCleanupMode);
        RadioButton rbModeFytOem = sheetView.findViewById(R.id.rbModeFytOem);
        TextView tvModeAutoNote = sheetView.findViewById(R.id.tvModeAutoNote);
        TextView tvModeFytOemNote = sheetView.findViewById(R.id.tvModeFytOemNote);
        MaterialButton btnOpenFytDiag = sheetView.findViewById(R.id.btnOpenFytDiagnosticsFromSheet);
        TextView tvModeNativeNote = sheetView.findViewById(R.id.tvModeNativeNote);
        TextView tvModeRecentsNote = sheetView.findViewById(R.id.tvModeRecentsNote);
        TextView tvRecentsA11yHealthSeparate = sheetView.findViewById(R.id.tvRecentsA11yHealthSeparate);
        TextView tvModeShizukuNote = sheetView.findViewById(R.id.tvModeShizukuNote);
        MaterialButton btnGrantRecents = sheetView.findViewById(R.id.btnGrantRecentsA11y);
        MaterialButton btnRecheckRecents = sheetView.findViewById(R.id.btnRecheckRecentsA11y);
        MaterialButton btnTestSingleCardFromSheet = sheetView.findViewById(R.id.btnTestSingleCardFromSheet);
        MaterialButton btnGrantShizuku = sheetView.findViewById(R.id.btnGrantShizuku);

        MaterialSwitch switchForceStop = sheetView.findViewById(R.id.switchShizukuForceStop);
        MaterialButton btnManageConsent = sheetView.findViewById(R.id.btnManageForceStopConsent);

        RadioGroup rgScope = sheetView.findViewById(R.id.rgCleanupScope);
        ChipGroup chipGroupWait = sheetView.findViewById(R.id.chipGroupWait);
        MaterialButton btnManageExclusions = sheetView.findViewById(R.id.btnManageExclusions);
        MaterialButton btnViewImmutable = sheetView.findViewById(R.id.btnViewImmutableProtections);
        MaterialButton btnPreview = sheetView.findViewById(R.id.btnPreviewCleanup);
        MaterialButton btnRunTest = sheetView.findViewById(R.id.btnRunCleanupTestFromSheet);
        MaterialButton btnClose = sheetView.findViewById(R.id.btnCloseCleanupSheet);

        Runnable refreshCapabilityNotes = () -> {
            CleanupCapabilityEvaluator.DeviceEnvironment env =
                    CleanupEngine.inspectEnvironment(ctx, LaunchSequenceCoordinator.SOURCE_MANUAL_TEST);
            CleanupCapabilityEvaluator.ResolutionResult autoRes =
                    CleanupCapabilityEvaluator.resolve(CleanupMode.AUTO, env);
            CleanupCapabilityEvaluator.BackendAssessment fytA =
                    CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.FYT_OEM, env);
            CleanupCapabilityEvaluator.BackendAssessment nativeA =
                    CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.NATIVE_BG, env);
            CleanupCapabilityEvaluator.BackendAssessment recentsA =
                    CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.RECENTS_A11Y, env);
            CleanupCapabilityEvaluator.BackendAssessment shizukuA =
                    CleanupCapabilityEvaluator.assessConcreteBackend(CleanupMode.SHIZUKU, env);

            tvModeAutoNote.setText(autoRes.explanation);
            rbModeFytOem.setEnabled(fytA.executableNow);
            tvModeFytOemNote.setText("[" + fytA.statusBadge + "] " + fytA.detail);
            tvModeNativeNote.setText("[" + nativeA.statusBadge + "] " + nativeA.detail);
            tvModeRecentsNote.setText("[" + recentsA.statusBadge + "] " + recentsA.detail);
            tvModeShizukuNote.setText("[" + shizukuA.statusBadge + "] " + shizukuA.detail);

            RecentsAccessibilityGateway.AccessibilityHealth h = env.recentsHealth;
            boolean readyForTrial = h != null && h.isAuthorizedAndConnected();
            if (tvRecentsA11yHealthSeparate != null) {
                if (h != null) {
                    String ts = h.lastStateChangeWallMs > 0L
                            ? new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(h.lastStateChangeWallMs))
                            : "尚未連線";
                    tvRecentsA11yHealthSeparate.setText("無障礙授權：" + h.getAuthorizationLabel()
                            + "｜服務連線：" + h.getConnectionLabel()
                            + "\n狀態更新：" + ts + "｜" + (readyForTrial ? "可進行停妥單卡測試" : "目前不可執行逐卡動作"));
                } else {
                    tvRecentsA11yHealthSeparate.setText("無障礙授權：未知｜服務連線：未知");
                }
            }
            if (btnTestSingleCardFromSheet != null) {
                btnTestSingleCardFromSheet.setEnabled(readyForTrial);
                btnTestSingleCardFromSheet.setText(readyForTrial
                        ? "安全停車逐卡測試（先試 1 張無害 App）"
                        : "服務未就緒（請先開啟並連線無障礙）");
            }
            btnGrantShizuku.setVisibility(
                    shizukuA.status == CleanupMode.BackendStatus.PERMISSION_REQUIRED ? View.VISIBLE : View.GONE);

            Set<String> consented = PrefsManager.getShizukuForceStopConsentedPackages(ctx);
            btnManageConsent.setText("管理強制停止同意清單 (" + consented.size() + ")");
            Set<String> excluded = PrefsManager.getCleanupExcludedPackages(ctx);
            btnManageExclusions.setText("管理自訂排除清單 (" + excluded.size() + ")");
        };
        refreshCapabilityNotes.run();

        String savedMode = PrefsManager.getPreLaunchCleanupMode(ctx);
        if (CleanupMode.FYT_OEM.equals(savedMode) && rbModeFytOem.isEnabled()) {
            rgMode.check(R.id.rbModeFytOem);
        } else if (CleanupMode.NATIVE_BG.equals(savedMode)) {
            rgMode.check(R.id.rbModeNative);
        } else if (CleanupMode.RECENTS_A11Y.equals(savedMode)) {
            rgMode.check(R.id.rbModeRecentsA11y);
        } else if (CleanupMode.SHIZUKU.equals(savedMode)) {
            rgMode.check(R.id.rbModeShizuku);
        } else {
            rgMode.check(R.id.rbModeAuto);
        }

        rgMode.setOnCheckedChangeListener((g, id) -> {
            String m = CleanupMode.AUTO;
            if (id == R.id.rbModeFytOem) {
                if (!rbModeFytOem.isEnabled()) return;
                m = CleanupMode.FYT_OEM;
            } else if (id == R.id.rbModeNative) m = CleanupMode.NATIVE_BG;
            else if (id == R.id.rbModeRecentsA11y) m = CleanupMode.RECENTS_A11Y;
            else if (id == R.id.rbModeShizuku) m = CleanupMode.SHIZUKU;
            PrefsManager.setPreLaunchCleanupMode(ctx, m);
            refreshDynamicState();
        });

        btnOpenFytDiag.setOnClickListener(v -> {
            sheet.dismiss();
            showFytOemDiagnosticsSheet();
        });

        btnGrantRecents.setOnClickListener(v -> showRecentsAccessibilityDisclosureAndOpenSettings());
        if (btnRecheckRecents != null) {
            btnRecheckRecents.setOnClickListener(v -> {
                FytDiagnosticManager.refreshAccessibilityLifecycleSnapshot(ctx);
                refreshCapabilityNotes.run();
                refreshDynamicState();
                RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
                if (gw != null) {
                    RecentsAccessibilityGateway.AccessibilityHealth h = gw.snapshot();
                    Toast.makeText(ctx,
                            "已重新檢查：無障礙授權=" + h.getAuthorizationLabel()
                                    + "｜服務連線=" + h.getConnectionLabel(),
                            Toast.LENGTH_SHORT).show();
                }
            });
        }
        if (btnTestSingleCardFromSheet != null) {
            btnTestSingleCardFromSheet.setOnClickListener(v -> {
                sheet.dismiss();
                launchGuidedSingleCardTrial(ctx);
            });
        }
        btnGrantShizuku.setOnClickListener(v -> {
            ShizukuCleanupBackend.requestPermission();
            Toast.makeText(ctx, "已送出 Shizuku 授權請求", Toast.LENGTH_SHORT).show();
        });

        switchForceStop.setChecked(PrefsManager.isShizukuForceStopEnabled(ctx));
        switchForceStop.setOnCheckedChangeListener((b, checked) -> {
            if (checked) {
                new MaterialAlertDialogBuilder(ctx)
                        .setTitle("確認啟用 Shizuku 強制停止？")
                        .setMessage("強制停止（am force-stop）會中止該 App 的背景同步、通知推播與排程，直到下次開啟。"
                                + "即使開啟此開關，系統也僅會對您於「強制停止同意清單」中明確勾選的一般 App 執行。")
                        .setPositiveButton("我了解風險並啟用", (d, w) -> {
                            PrefsManager.setShizukuForceStopEnabled(ctx, true);
                            refreshCapabilityNotes.run();
                            refreshDynamicState();
                        })
                        .setNegativeButton("取消", (d, w) -> switchForceStop.setChecked(false))
                        .setOnCancelListener(d -> switchForceStop.setChecked(false))
                        .show();
            } else {
                PrefsManager.setShizukuForceStopEnabled(ctx, false);
                refreshCapabilityNotes.run();
                refreshDynamicState();
            }
        });

        btnManageConsent.setOnClickListener(v ->
                showMultiPackagePickerDialog(
                        "選擇允許 Shizuku 強制停止的 App",
                        PrefsManager.getShizukuForceStopConsentedPackages(ctx),
                        updated -> {
                            PrefsManager.saveShizukuForceStopConsentedPackages(ctx, updated);
                            refreshCapabilityNotes.run();
                        }));

        String savedScope = PrefsManager.getPreLaunchCleanupScope(ctx);
        rgScope.check(BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY.equals(savedScope)
                ? R.id.rbScopeQueueOnly : R.id.rbScopeAllUser);
        rgScope.setOnCheckedChangeListener((g, id) -> {
            String s = (id == R.id.rbScopeQueueOnly)
                    ? BackgroundCleanupPolicy.SCOPE_QUEUE_ONLY
                    : BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS;
            PrefsManager.setPreLaunchCleanupScope(ctx, s);
            refreshDynamicState();
        });

        int waitSec = PrefsManager.getPreLaunchCleanupWaitSeconds(ctx);
        chipGroupWait.check(waitSecondsToChipId(waitSec));
        chipGroupWait.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (!checkedIds.isEmpty()) {
                PrefsManager.setPreLaunchCleanupWaitSeconds(ctx, chipIdToWaitSeconds(checkedIds.get(0)));
                refreshDynamicState();
            }
        });

        btnManageExclusions.setOnClickListener(v ->
                showMultiPackagePickerDialog(
                        "管理清理自訂排除清單（永不清理）",
                        PrefsManager.getCleanupExcludedPackages(ctx),
                        updated -> {
                            PrefsManager.saveCleanupExcludedPackages(ctx, updated);
                            refreshCapabilityNotes.run();
                        }));

        btnViewImmutable.setOnClickListener(v -> {
            StringBuilder sb = new StringBuilder();
            for (String line : BackgroundCleanupPolicy.getImmutableProtectionSummaryLines()) {
                sb.append("• ").append(line).append("\n\n");
            }
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("不可覆寫之系統／車機保護名單")
                    .setMessage(sb.toString().trim())
                    .setPositiveButton("了解", null)
                    .show();
        });

        btnPreview.setOnClickListener(v -> showCleanupPreviewDialog());

        btnRunTest.setOnClickListener(v -> {
            sheet.dismiss();
            String selectedMode = PrefsManager.getPreLaunchCleanupMode(ctx);
            if (CleanupMode.RECENTS_A11Y.equals(selectedMode) && BackgroundCleanupPolicy.isLikelyCarHeadUnit(ctx)) {
                launchGuidedSingleCardTrial(ctx);
                return;
            }
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).triggerManualCleanupTest(false);
            }
        });

        btnClose.setOnClickListener(v -> sheet.dismiss());
        sheet.show();
    }

    private void dismissActiveBottomSheet() {
        if (activeBottomSheet != null && activeBottomSheet.isShowing()) {
            activeBottomSheet.dismiss();
        }
        activeBottomSheet = null;
    }

    private void showRecentsAccessibilityDisclosureAndOpenSettings() {
        Context ctx = getContext();
        if (ctx == null) return;
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("啟用獨立最近任務清理無障礙說明")
                .setMessage("• 用途：僅在您停妥手動執行清理或結構掃描的短暫期間（最多 10 秒），辨識系統最近任務畫面中的指定一般 App 卡片並逐張移除，絕不點擊「全部清除」。\n"
                        + "• 隱私保證：作業期間外完全不處理無障礙事件，不讀取私人 App 內容、鍵盤、通知或帳密，不傳送任何畫面資料。\n"
                        + "• 語音隔離：完全獨立於既有 Gemini 語音無障礙服務，不影響方控語音功能。\n"
                        + "• 撤銷方式：隨時可至「系統設定 → 無障礙 → FYT 最近任務清理輔助」關閉。")
                .setPositiveButton("前往無障礙設定", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        Toast.makeText(ctx, "請於已安裝服務中開啟「FYT 最近任務清理輔助」", Toast.LENGTH_LONG).show();
                    } catch (Exception e) {
                        Toast.makeText(ctx, "無法開啟無障礙設定頁面", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /**
     * Phase 3 safe, guided single-card (or 2-card) parked manual trial flow:
     * 1. Probes separated Authorization & Connection health via replaceable gateway & policy.
     * 2. Lets user explicitly pick 1 harmless eligible user app (never pre-selecting stocks/music/nav/OEM).
     * 3. Requires explicit parked + no-reversing safety confirmation before dispatching a single card action.
     */
    private void launchGuidedSingleCardTrial(Context ctx) {
        if (ctx == null) return;
        RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
        RecentsAccessibilityGateway.AccessibilityHealth h = gw != null ? gw.snapshot() : null;
        AccessibilityRecoveryPolicy policy = AndroidRecentsAccessibilityGateway.getRecoveryPolicy();
        AccessibilityRecoveryPolicy.RecoveryDecision dec = policy.evaluate(
                h,
                new AccessibilityRecoveryPolicy.TriggerContext(
                        LaunchSequenceCoordinator.SOURCE_MANUAL_TEST, true,
                        BackgroundCleanupPolicy.isLikelyCarHeadUnit(ctx), true, false));

        if (dec.action == AccessibilityRecoveryPolicy.RecoveryAction.GUIDE_USER_TO_SETTINGS) {
            showRecentsAccessibilityDisclosureAndOpenSettings();
            return;
        }
        if (dec.action != AccessibilityRecoveryPolicy.RecoveryAction.PROCEED_MANUAL_CLEANUP) {
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("獨立清理無障礙尚未就緒")
                    .setMessage((h != null
                            ? "無障礙授權：" + h.getAuthorizationLabel() + "｜服務連線：" + h.getConnectionLabel() + "\n\n"
                            : "") + dec.userMessage)
                    .setPositiveButton("前往無障礙設定", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                        } catch (Exception ignored) {
                        }
                    })
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }

        // Filter strictly to ELIGIBLE normal user apps (zero protected/OEM/system/home/active apps!)
        List<BackgroundCleanupPolicy.CleanupDecision> decisions =
                BackgroundCleanupPolicy.planCleanupForDevice(
                        ctx,
                        BackgroundCleanupPolicy.SCOPE_ALL_USER_APPS,
                        launchQueue,
                        PrefsManager.getCleanupExcludedPackages(ctx));
        Set<String> eligiblePkgs = new HashSet<>();
        for (BackgroundCleanupPolicy.CleanupDecision d : decisions) {
            if (d.isEligible()) eligiblePkgs.add(d.packageName);
        }

        List<AppPickerAdapter.AppEntry> all = loadLaunchableApps();
        List<AppPickerAdapter.AppEntry> safeHarmless = new ArrayList<>();
        for (AppPickerAdapter.AppEntry e : all) {
            if (eligiblePkgs.contains(e.packageName)) {
                safeHarmless.add(e);
            }
        }
        if (safeHarmless.isEmpty()) {
            Toast.makeText(ctx, "目前沒有符合安全政策的無害一般 App 可供單卡測試", Toast.LENGTH_LONG).show();
            return;
        }

        String[] labels = new String[safeHarmless.size()];
        boolean[] checked = new boolean[safeHarmless.size()]; // ZERO pre-selected!
        for (int i = 0; i < safeHarmless.size(); i++) {
            labels[i] = safeHarmless.get(i).appName + " (" + safeHarmless.get(i).packageName + ")";
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("選擇 1 個無害普通 App 進行單卡測試（最多 2 個）")
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (isChecked) {
                        int count = 0;
                        for (boolean b : checked) if (b) count++;
                        if (count > 2) {
                            checked[which] = false;
                            ((androidx.appcompat.app.AlertDialog) dialog).getListView().setItemChecked(which, false);
                            Toast.makeText(ctx, "安全試驗每輪最多選擇 2 個無害 App（建議先試 1 個）", Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setPositiveButton("下一步（安全確認）", (d, w) -> {
                    ArrayList<String> selectedPkgs = new ArrayList<>();
                    ArrayList<String> selectedLabels = new ArrayList<>();
                    for (int i = 0; i < safeHarmless.size(); i++) {
                        if (checked[i]) {
                            selectedPkgs.add(safeHarmless.get(i).packageName);
                            selectedLabels.add(safeHarmless.get(i).appName);
                        }
                    }
                    if (selectedPkgs.isEmpty()) {
                        Toast.makeText(ctx, "請至少選擇 1 個已開啟的無害普通 App（如計算機）", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    new MaterialAlertDialogBuilder(ctx)
                            .setTitle("停車安全確認（逐卡試驗）")
                            .setMessage("目標卡片：" + joinStrings(selectedLabels, "、") + "\n\n"
                                    + "• 請確認車輛已完全停妥、拉起手煞車、無倒車影像或重要行車畫面。\n"
                                    + "• 本操作僅嘗試對所選卡片呼叫公開單卡移除動作，絕不點擊「全部清除」或分割畫面鈕，且自動保護自身與所有車機關鍵服務。\n"
                                    + "• 如出現任何異常請立即切回桌面並停用本模式。")
                            .setPositiveButton("確認已停妥，開始逐卡測試", (d2, w2) -> {
                                if (getActivity() instanceof MainActivity) {
                                    ((MainActivity) getActivity()).triggerTargetedSingleCardTest(selectedPkgs, true);
                                }
                            })
                            .setNegativeButton("取消", null)
                            .show();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCleanupPreviewDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        BackgroundCleanupPolicy.CleanupPreview preview = BackgroundCleanupPolicy.previewCleanup(
                ctx,
                PrefsManager.getPreLaunchCleanupScope(ctx),
                launchQueue,
                PrefsManager.getCleanupExcludedPackages(ctx));

        StringBuilder sb = new StringBuilder();
        sb.append("此預覽僅讀取目前裝置設定，不會對任何 App 執行清理或啟動。\n\n");
        sb.append("• 符合條件候選數：").append(preview.eligiblePackages.size()).append(" 個\n");
        sb.append("• 系統／車機保護跳過：").append(preview.protectedDecisions.size()).append(" 個\n");
        sb.append("• 使用者排除清單：").append(preview.userExcludedPackages.size()).append(" 個\n");
        if (!preview.activeOrForegroundPackages.isEmpty()) {
            sb.append("• 前景使用中保護：").append(preview.activeOrForegroundPackages.size()).append(" 個\n");
        }
        if (!preview.missingPackages.isEmpty()) {
            sb.append("• 清單中未安裝：").append(preview.missingPackages.size()).append(" 個\n");
        }
        sb.append("\n【候選清單（最多顯示 30 筆）】\n");
        if (preview.eligiblePackages.isEmpty()) {
            sb.append("（目前無符合清理條件之一般 App）\n");
        } else {
            int limit = Math.min(preview.eligiblePackages.size(), 30);
            for (int i = 0; i < limit; i++) {
                sb.append("• ").append(preview.eligiblePackages.get(i)).append('\n');
            }
            if (preview.eligiblePackages.size() > limit) {
                sb.append("…等共 ").append(preview.eligiblePackages.size()).append(" 個\n");
            }
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("清理目標預覽（唯讀）")
                .setMessage(sb.toString().trim())
                .setPositiveButton("關閉", null)
                .show();
    }

    private interface PackageSetCallback {
        void onSaved(Set<String> selected);
    }

    private void showMultiPackagePickerDialog(String title, Set<String> currentSelected, PackageSetCallback cb) {
        Context ctx = getContext();
        if (ctx == null) return;
        List<AppPickerAdapter.AppEntry> all = loadLaunchableApps();
        List<AppPickerAdapter.AppEntry> selectable = new ArrayList<>();
        for (AppPickerAdapter.AppEntry entry : all) {
            if (!BackgroundCleanupPolicy.isCriticalPackageName(entry.packageName)) {
                selectable.add(entry);
            }
        }
        if (selectable.isEmpty()) {
            Toast.makeText(ctx, "目前無可選的一般應用程式", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[selectable.size()];
        boolean[] checked = new boolean[selectable.size()];
        for (int i = 0; i < selectable.size(); i++) {
            AppPickerAdapter.AppEntry e = selectable.get(i);
            labels[i] = e.appName + " (" + e.packageName + ")";
            checked[i] = currentSelected.contains(e.packageName);
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(title)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("儲存", (d, w) -> {
                    Set<String> result = new LinkedHashSet<>();
                    for (int i = 0; i < selectable.size(); i++) {
                        if (checked[i]) result.add(selectable.get(i).packageName);
                    }
                    cb.onSaved(result);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // endregion

    // region FYT OEM Cleanup Diagnostics BottomSheet

    public void showFytOemDiagnosticsSheet() {
        Context ctx = getContext();
        if (ctx == null) return;

        dismissActiveBottomSheet();
        BottomSheetDialog sheet = new BottomSheetDialog(ctx);
        activeBottomSheet = sheet;
        sheet.setOnDismissListener(d -> {
            if (activeBottomSheet == sheet) activeBottomSheet = null;
        });

        View sheetView = LayoutInflater.from(ctx).inflate(R.layout.dialog_fyt_diagnostics, null);
        sheet.setContentView(sheetView);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        sheet.getBehavior().setSkipCollapsed(true);

        TextView tvStage = sheetView.findViewById(R.id.tvFytDiagStageTitle);
        TextView tvRomInfo = sheetView.findViewById(R.id.tvFytDiagRomInfo);
        TextView tvPermHint = sheetView.findViewById(R.id.tvFytDiagPermissionHint);
        TextView tvSelectedApps = sheetView.findViewById(R.id.tvFytDiagSelectedApps);
        TextView tvRecentsScanStatus = sheetView.findViewById(R.id.tvFytDiagRecentsScanStatus);

        MaterialButton btnPickApps = sheetView.findViewById(R.id.btnFytDiagPickApps);
        MaterialButton btnStartBaseline = sheetView.findViewById(R.id.btnFytDiagStartBaseline);
        MaterialButton btnCompleteOem = sheetView.findViewById(R.id.btnFytDiagCompleteOem);
        MaterialButton btnRunAppCompare = sheetView.findViewById(R.id.btnFytDiagRunAppCompare);
        MaterialButton btnRecordAppCompare = sheetView.findViewById(R.id.btnFytDiagRecordAppCompare);
        MaterialButton btnScanRecentsUi = sheetView.findViewById(R.id.btnFytDiagScanRecentsUi);
        MaterialButton btnSingleCardTrial = sheetView.findViewById(R.id.btnFytDiagSingleCardTrial);
        MaterialButton btnPreview = sheetView.findViewById(R.id.btnFytDiagPreview);
        MaterialButton btnExportJson = sheetView.findViewById(R.id.btnFytDiagExportJson);
        MaterialButton btnExportTxt = sheetView.findViewById(R.id.btnFytDiagExportTxt);
        MaterialButton btnDelete = sheetView.findViewById(R.id.btnFytDiagDelete);
        MaterialButton btnClose = sheetView.findViewById(R.id.btnFytDiagClose);

        final Set<String> draftSelectedApps = new LinkedHashSet<>();
        FytCleanupDiagnosticSession initial = FytDiagnosticManager.loadSession(ctx);
        if (initial != null && !initial.selectedTestPackages.isEmpty()) {
            draftSelectedApps.addAll(initial.selectedTestPackages);
        }

        Runnable refreshSheet = () -> {
            FytCleanupDiagnosticSession session = FytDiagnosticManager.loadSession(ctx);
            FytOemEnvironmentInspector.DeviceSignals signals = FytOemEnvironmentInspector.inspectDevice(ctx);
            FytOemEnvironmentInspector.FytOemAssessment assess = FytOemEnvironmentInspector.evaluate(signals);
            boolean hasUsage = AppLaunchReliabilityHelper.hasUsageStatsPermission(ctx);

            tvRomInfo.setText("裝置：" + assess.romSummary
                    + "｜FYT 偵測：" + assess.badgeText
                    + "｜系統 OEM 套件數：" + signals.detectedOemPackages.size());
            tvPermHint.setText(hasUsage
                    ? "已授權「使用情況存取」：將於完成原廠清理時一併記錄該時段進入前景的套件名稱。"
                    : "未授權「使用情況存取」（選用）：仍可正常記錄 ROM、FLAG_STOPPED 與自身存活狀態，但無法自動觀測原廠清理按鈕套件。");

            if (session == null || !session.hasExportableData()) {
                tvStage.setText("狀態：尚未開始（請先選取 2–3 個無害測試 App）");
            } else {
                String recoveredNote = session.diagAppRestartedDuringOemClean
                        ? "\n★ 偵測到原廠清理曾終止本程式，已自動還原前測紀錄。" : "";
                tvStage.setText("狀態：" + FytCleanupDiagnosticSession.getStageLabel(session.stage)
                        + "（會話 " + session.sessionId + "）" + recoveredNote);
            }

            List<String> activePkgs = (session != null && !session.selectedTestPackages.isEmpty())
                    ? session.selectedTestPackages : new ArrayList<>(draftSelectedApps);
            btnPickApps.setText("選擇測試 App (" + activePkgs.size() + ")");
            if (activePkgs.isEmpty()) {
                tvSelectedApps.setText("尚未選取。請先開啟 2–3 個無害一般 App（勿選導航、通話、音樂或原廠服務）後於此勾選。");
            } else {
                tvSelectedApps.setText("選定測試 App：" + joinStrings(activePkgs, "、"));
            }

            boolean hasSavedSession = session != null && session.hasExportableData();
            boolean canCompleteOem = session != null
                    && FytCleanupDiagnosticSession.STAGE_WAITING_OEM_CLEAN.equals(session.stage);
            boolean canRunAppCompare = session != null
                    && (FytCleanupDiagnosticSession.STAGE_OEM_CLEAN_DONE.equals(session.stage)
                    || FytCleanupDiagnosticSession.STAGE_COMPLETED.equals(session.stage));
            boolean canFinishAppCompare = session != null
                    && FytCleanupDiagnosticSession.STAGE_WAITING_APP_COMPARE.equals(session.stage);

            btnCompleteOem.setEnabled(canCompleteOem);
            btnRunAppCompare.setEnabled(canRunAppCompare);
            btnRecordAppCompare.setEnabled(canFinishAppCompare);
            btnPreview.setEnabled(hasSavedSession);
            btnExportJson.setEnabled(hasSavedSession);
            btnExportTxt.setEnabled(hasSavedSession);
            btnDelete.setEnabled(hasSavedSession);

            RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
            RecentsAccessibilityGateway.AccessibilityHealth h = gw != null ? gw.snapshot() : null;
            boolean recentsConnected = h != null && h.isAuthorizedAndConnected();
            String authConnLine = h != null
                    ? ("無障礙授權：" + h.getAuthorizationLabel() + "｜服務連線：" + h.getConnectionLabel())
                    : "無障礙授權：未知｜服務連線：未知";
            if (tvRecentsScanStatus != null) {
                if (session != null && session.recentsUiStructureJson != null
                        && !session.recentsUiStructureJson.trim().isEmpty()) {
                    try {
                        JSONObject ro = new JSONObject(session.recentsUiStructureJson);
                        String st = ro.optString("status", "UNKNOWN");
                        String host = ro.optString("recentsHostPackage",
                                ro.optString("activeWindowPackage", "<unknown>"));
                        int count = ro.optInt("nodeCount", 0);
                        tvRecentsScanStatus.setText(authConnLine
                                + "\n已保存最近任務結構：" + st + "｜宿主 " + host + "｜節點 " + count + " 個");
                    } catch (Exception e) {
                        tvRecentsScanStatus.setText(authConnLine + "\n已保存最近任務唯讀結構（可於步驟 4 匯出）");
                    }
                } else {
                    tvRecentsScanStatus.setText(authConnLine + "\n"
                            + (recentsConnected
                            ? "服務已就緒，停妥後可單次唯讀掃描或進行 1 張無害卡片測試。"
                            : "尚未就緒（獨立於 Gemini 語音，點下方按鈕前往系統無障礙開啟）。"));
                }
            }
            if (btnScanRecentsUi != null) {
                btnScanRecentsUi.setText(recentsConnected
                        ? "掃描原廠最近任務結構（唯讀）"
                        : "啟用獨立無障礙以掃描最近任務結構");
            }
            if (btnSingleCardTrial != null) {
                btnSingleCardTrial.setEnabled(recentsConnected);
                btnSingleCardTrial.setText(recentsConnected
                        ? "安全停車逐卡測試（先試 1 張無害 App）"
                        : "安全停車逐卡測試（無障礙未連線）");
            }
        };
        refreshSheet.run();

        btnPickApps.setOnClickListener(v -> showMultiPackagePickerDialog(
                "選擇 2–3 個無害普通測試 App（勿選導航／通話／音樂）",
                draftSelectedApps,
                updated -> {
                    draftSelectedApps.clear();
                    int count = 0;
                    for (String p : updated) {
                        if (count >= 5) break;
                        draftSelectedApps.add(p);
                        count++;
                    }
                    refreshSheet.run();
                }));

        btnStartBaseline.setOnClickListener(v -> {
            if (draftSelectedApps.isEmpty()) {
                Toast.makeText(ctx, "請先選擇 1–3 個無害普通測試 App（建議先開啟它們再按開始紀錄）",
                        Toast.LENGTH_LONG).show();
                return;
            }
            FytDiagnosticManager.startOemBaseline(ctx, new ArrayList<>(draftSelectedApps));
            refreshSheet.run();
            refreshDynamicState();
            Toast.makeText(ctx,
                    "已保存前測基準！請現在手動點一次車機原廠清理，完成後返回按「完成原廠清理」。",
                    Toast.LENGTH_LONG).show();
        });

        btnCompleteOem.setOnClickListener(v -> promptOemUserObservationAndComplete(ctx, () -> {
            refreshSheet.run();
            refreshDynamicState();
        }));

        btnRunAppCompare.setOnClickListener(v -> {
            FytDiagnosticManager.startAppComparisonBaseline(ctx);
            refreshSheet.run();
            refreshDynamicState();
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).triggerManualCleanupTest();
            }
            Toast.makeText(ctx,
                    "已開始同條件 FYT-AutoStart 清理測試；待清理結束後請點「完成對照紀錄」。",
                    Toast.LENGTH_LONG).show();
        });

        btnRecordAppCompare.setOnClickListener(v -> promptAppCompareObservationAndComplete(ctx, () -> {
            refreshSheet.run();
            refreshDynamicState();
        }));

        if (btnScanRecentsUi != null) {
            btnScanRecentsUi.setOnClickListener(v -> {
                RecentsAccessibilityGateway gw = AndroidRecentsAccessibilityGateway.getGateway(ctx);
                if (gw == null || !gw.snapshot().isAuthorizedAndConnected()) {
                    showRecentsAccessibilityDisclosureAndOpenSettings();
                    return;
                }
                btnScanRecentsUi.setEnabled(false);
                btnScanRecentsUi.setText("正在唯讀掃描原廠最近任務結構...");
                Context appCtx = ctx.getApplicationContext();
                ExecutorService exec = Executors.newSingleThreadExecutor();
                exec.execute(() -> {
                    JSONObject snapshot = RecentsCleanupAccessibilityService.captureRecentsStructureDiagnostic(appCtx);
                    FytDiagnosticManager.saveRecentsStructureSnapshot(appCtx, snapshot);
                    String status = snapshot.optString("status", "UNKNOWN");
                    String host = snapshot.optString("recentsHostPackage",
                            snapshot.optString("activeWindowPackage", ""));
                    int nodes = snapshot.optInt("nodeCount", 0);
                    exec.shutdown();
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            btnScanRecentsUi.setEnabled(true);
                            if (isAdded()) {
                                refreshSheet.run();
                                refreshDynamicState();
                                Toast.makeText(appCtx,
                                        "最近任務結構掃描完成：" + status
                                                + (host.isEmpty() ? "" : "（" + host + "，" + nodes + " 節點）")
                                                + "，請於步驟 4 匯出 JSON／摘要",
                                        Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                });
            });
        }

        if (btnSingleCardTrial != null) {
            btnSingleCardTrial.setOnClickListener(v -> {
                sheet.dismiss();
                launchGuidedSingleCardTrial(ctx);
            });
        }

        btnPreview.setOnClickListener(v -> {
            FytCleanupDiagnosticSession session = FytDiagnosticManager.loadSession(ctx);
            if (session == null) return;
            new MaterialAlertDialogBuilder(ctx)
                    .setTitle("FYT 原廠清理診斷內容預覽")
                    .setMessage(session.toReadableSummary())
                    .setPositiveButton("關閉", null)
                    .show();
        });

        btnExportJson.setOnClickListener(v -> {
            String dateStr = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
            exportFytDiagJsonLauncher.launch("FYT-OEM-Diag-" + dateStr + ".json");
        });

        btnExportTxt.setOnClickListener(v -> {
            String dateStr = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
            exportFytDiagTxtLauncher.launch("FYT-OEM-Diag-" + dateStr + ".txt");
        });

        btnDelete.setOnClickListener(v -> new MaterialAlertDialogBuilder(ctx)
                .setTitle("清除本機 FYT 診斷紀錄？")
                .setMessage("將刪除已保存的前後測試紀錄，不影響您的啟動清單或清理設定。")
                .setPositiveButton("清除", (d, w) -> {
                    FytDiagnosticManager.clearSession(ctx);
                    draftSelectedApps.clear();
                    refreshSheet.run();
                    refreshDynamicState();
                    Toast.makeText(ctx, "已清除本機 FYT 診斷紀錄", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("取消", null)
                .show());

        btnClose.setOnClickListener(v -> sheet.dismiss());
        sheet.show();
    }

    private void promptOemUserObservationAndComplete(Context ctx, Runnable onCompleted) {
        final String[] locations = new String[]{
                "狀態列／導覽列一鍵清理鈕",
                "原廠桌面加速／清理捷徑",
                "最近任務畫面內「全部清除」鈕",
                "車機懸浮球／快捷面板",
                "其他位置／不確定"
        };
        final String[] recentsOutcomes = new String[]{
                "卡片全部消失",
                "卡片部分消失",
                "卡片未消失",
                "未檢查"
        };
        final String[] reopenOutcomes = new String[]{
                "測試 App 重新冷啟動（疑已終止）",
                "保持原畫面（疑未終止）",
                "尚未重開／不確定"
        };

        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (18 * getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad / 2, pad, 0);

        final int[] chosenLoc = new int[]{0};
        final int[] chosenRec = new int[]{0};
        final int[] chosenReopen = new int[]{2};

        layout.addView(makeChoiceLabel(ctx, "1. 您剛才按的原廠清理按鈕位於："));
        layout.addView(makeRadioChoices(ctx, locations, chosenLoc));
        layout.addView(makeChoiceLabel(ctx, "2. 原廠清理後，最近任務卡片（RECENTS）："));
        layout.addView(makeRadioChoices(ctx, recentsOutcomes, chosenRec));
        layout.addView(makeChoiceLabel(ctx, "3. 重開測試 App 時的現象（選填）："));
        layout.addView(makeRadioChoices(ctx, reopenOutcomes, chosenReopen));

        androidx.core.widget.NestedScrollView scroll = new androidx.core.widget.NestedScrollView(ctx);
        scroll.addView(layout);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("完成原廠清理後測紀錄")
                .setView(scroll)
                .setPositiveButton("儲存後測", (d, w) -> {
                    FytCleanupDiagnosticSession done = FytDiagnosticManager.completeOemClean(
                            ctx,
                            locations[chosenLoc[0]],
                            recentsOutcomes[chosenRec[0]],
                            reopenOutcomes[chosenReopen[0]]);
                    if (done != null) {
                        String msg = done.diagAppRestartedDuringOemClean
                                ? "已記錄後測（確認原廠清理曾終止本 App，前測已成功銜接）"
                                : "已記錄原廠清理後測，可匯出或繼續同條件 App 對照";
                        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
                    }
                    onCompleted.run();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void promptAppCompareObservationAndComplete(Context ctx, Runnable onCompleted) {
        final String[] recentsOutcomes = new String[]{
                "卡片未消失",
                "卡片部分消失",
                "卡片全部消失",
                "未檢查"
        };
        final int[] chosen = new int[]{0};
        new MaterialAlertDialogBuilder(ctx)
                .setTitle("完成 FYT-AutoStart 同條件對照")
                .setSingleChoiceItems(recentsOutcomes, 0, (d, which) -> chosen[0] = which)
                .setPositiveButton("儲存對照結果", (d, w) -> {
                    FytDiagnosticManager.completeAppComparison(
                            ctx,
                            PrefsManager.getLastCleanupResult(ctx),
                            recentsOutcomes[chosen[0]]);
                    Toast.makeText(ctx, "已完成雙組對照，請至步驟 4 檢視並匯出 JSON／摘要", Toast.LENGTH_LONG).show();
                    onCompleted.run();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private TextView makeChoiceLabel(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextSize(14f);
        tv.setPadding(0, (int) (10 * getResources().getDisplayMetrics().density), 0, 4);
        return tv;
    }

    private RadioGroup makeRadioChoices(Context ctx, String[] items, int[] holder) {
        RadioGroup rg = new RadioGroup(ctx);
        for (int i = 0; i < items.length; i++) {
            RadioButton rb = new RadioButton(ctx);
            rb.setId(View.generateViewId());
            rb.setText(items[i]);
            final int idx = i;
            rb.setOnClickListener(v -> holder[0] = idx);
            rg.addView(rb);
            if (i == holder[0]) {
                rg.check(rb.getId());
            }
        }
        return rg;
    }

    private void writeFytDiagnosticSessionToUri(Uri uri, boolean asJson) {
        Context ctx = getContext();
        if (ctx == null) return;
        FytCleanupDiagnosticSession session = FytDiagnosticManager.loadSession(ctx);
        if (session == null || !session.hasExportableData()) {
            Toast.makeText(ctx, "目前沒有可匯出的 FYT 診斷紀錄", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String content = asJson ? session.toJson().toString(2) : session.toReadableSummary();
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(content.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
            Toast.makeText(ctx, asJson
                    ? "已匯出 FYT 診斷 JSON（不含帳密與螢幕個資）"
                    : "已匯出 FYT 診斷繁中摘要（不含帳密與螢幕個資）", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "匯出失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // endregion

    // region Diagnostics Viewer & Export

    public void showDiagnosticLogsDialog() {
        Context ctx = getContext();
        if (ctx == null) return;
        String text = PrefsManager.exportPrivacySafeDiagnosticsText(ctx);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("啟動與清理診斷紀錄")
                .setMessage(text)
                .setPositiveButton("關閉", null)
                .setNeutralButton("匯出文字檔", (d, w) -> {
                    String dateStr = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
                    exportDiagLauncher.launch("FYT-AutoStart-Diagnostics-" + dateStr + ".txt");
                })
                .setNegativeButton("清除紀錄", (d, w) -> {
                    PrefsManager.clearDiagnosticLogs(ctx);
                    PrefsManager.clearLastCleanupResult(ctx);
                    refreshDynamicState();
                    Toast.makeText(ctx, "已清除本機診斷紀錄", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void writeDiagnosticsToUri(Uri uri) {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            String text = PrefsManager.exportPrivacySafeDiagnosticsText(ctx);
            try (OutputStream os = ctx.getContentResolver().openOutputStream(uri)) {
                if (os != null) {
                    os.write(text.getBytes(StandardCharsets.UTF_8));
                    os.flush();
                }
            }
            Toast.makeText(ctx, "診斷報告匯出成功（不含敏感個資與密碼）", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(ctx, "匯出診斷報告失敗：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // endregion

    // region App Picker & Control Action Config Dialogs

    private void showAppPickerDialog(int editPosition) {
        Context ctx = getContext();
        if (ctx == null) return;
        View dialogView = LayoutInflater.from(ctx).inflate(R.layout.dialog_app_picker, null);
        EditText etSearch = dialogView.findViewById(R.id.etSearchApp);
        CheckBox cbShowSystem = dialogView.findViewById(R.id.cbShowSystemApps);
        TextView tvPickerEmpty = dialogView.findViewById(R.id.tvPickerEmpty);
        RecyclerView rvPicker = dialogView.findViewById(R.id.rvAppPicker);

        List<AppPickerAdapter.AppEntry> installedApps = loadLaunchableApps();
        Set<String> addedPackages = new HashSet<>();
        if (editPosition < 0) {
            for (LaunchItem item : launchQueue) {
                if (LaunchItem.TYPE_APP.equals(item.getType())) {
                    addedPackages.add(item.getPackageName());
                }
            }
        }

        final androidx.appcompat.app.AlertDialog[] dialogHolder = new androidx.appcompat.app.AlertDialog[1];
        AppPickerAdapter pickerAdapter = new AppPickerAdapter(ctx, installedApps, addedPackages, entry -> {
            if (editPosition >= 0 && editPosition < launchQueue.size()) {
                LaunchItem existing = launchQueue.get(editPosition);
                existing.setPackageName(entry.packageName);
                existing.setAppName(entry.appName);
                PrefsManager.saveLaunchQueue(ctx, launchQueue);
                queueAdapter.notifyItemChanged(editPosition);
                if (dialogHolder[0] != null) dialogHolder[0].dismiss();
            } else {
                appendQueueItem(LaunchItem.createApp(entry.packageName, entry.appName, 5));
            }
        });

        pickerAdapter.setOnFilterCountChangedListener(count -> {
            tvPickerEmpty.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
            rvPicker.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
        });

        rvPicker.setLayoutManager(new LinearLayoutManager(ctx));
        rvPicker.setAdapter(pickerAdapter);

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                pickerAdapter.setFilter(s.toString(), cbShowSystem.isChecked());
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        cbShowSystem.setOnCheckedChangeListener((buttonView, isChecked) ->
                pickerAdapter.setFilter(etSearch.getText().toString(), isChecked));

        dialogHolder[0] = new MaterialAlertDialogBuilder(ctx)
                .setTitle(editPosition >= 0 ? "替換啟動應用程式" : "選擇要加入的應用程式")
                .setView(dialogView)
                .setPositiveButton(editPosition >= 0 ? "取消" : "完成", null)
                .show();
    }

    private void showVolumeConfigDialog(int editPosition, int initialPercent) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvPercent = new TextView(ctx);
        tvPercent.setTextSize(16f);
        tvPercent.setText("媒體音量：" + initialPercent + "%");

        SeekBar seekBar = new SeekBar(ctx);
        seekBar.setMax(100);
        seekBar.setProgress(initialPercent);
        seekBar.setPadding(0, pad / 2, 0, pad / 2);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                tvPercent.setText("媒體音量：" + progress + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {}

            @Override
            public void onStopTrackingTouch(SeekBar sb) {}
        });

        container.addView(tvPercent);
        container.addView(seekBar);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(editPosition >= 0 ? "編輯媒體音量" : "設定媒體音量")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (d, w) -> {
                    if (editPosition >= 0 && editPosition < launchQueue.size()) {
                        launchQueue.get(editPosition).setVolumePercent(seekBar.getProgress());
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createVolume(seekBar.getProgress(), 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showMediaKeyConfigDialog(int editPosition, @Nullable LaunchItem existing) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvActionLabel = new TextView(ctx);
        tvActionLabel.setText("控制動作：");
        container.addView(tvActionLabel);

        final String[] labels = new String[]{
                "播放 (Play)", "暫停 (Pause)", "下一首 (Next)", "上一首 (Previous)"
        };
        final String[] actions = new String[]{
                LaunchItem.MEDIA_PLAY, LaunchItem.MEDIA_PAUSE, LaunchItem.MEDIA_NEXT, LaunchItem.MEDIA_PREVIOUS
        };

        RadioGroup radioGroup = new RadioGroup(ctx);
        String currentAction = existing != null ? existing.getMediaAction() : LaunchItem.MEDIA_PLAY;
        int checkedId = 0;
        for (int i = 0; i < labels.length; i++) {
            RadioButton rb = new RadioButton(ctx);
            rb.setId(View.generateViewId());
            rb.setText(labels[i]);
            rb.setTag(actions[i]);
            radioGroup.addView(rb);
            if (actions[i].equals(currentAction) || (i == 0 && checkedId == 0)) {
                checkedId = rb.getId();
            }
        }
        radioGroup.check(checkedId);
        container.addView(radioGroup);

        TextView tvTargetLabel = new TextView(ctx);
        tvTargetLabel.setText("目標播放器：");
        tvTargetLabel.setPadding(0, pad / 2, 0, 4);
        container.addView(tvTargetLabel);

        final String[] selectedPkg = new String[]{
                existing != null ? existing.getTargetPackage() : LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS
        };
        final String[] selectedName = new String[]{
                existing != null ? existing.getTargetAppName() : ""
        };

        Button btnPickTarget = new MaterialButton(ctx);
        updateMediaTargetButtonText(btnPickTarget, selectedPkg[0], selectedName[0]);
        btnPickTarget.setOnClickListener(v -> showMediaTargetPickerDialog((pkg, name) -> {
            selectedPkg[0] = pkg;
            selectedName[0] = name;
            updateMediaTargetButtonText(btnPickTarget, pkg, name);
        }));
        container.addView(btnPickTarget);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(editPosition >= 0 ? "修改媒體播放控制動作" : "新增媒體播放控制動作")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (dialog, which) -> {
                    int checked = radioGroup.getCheckedRadioButtonId();
                    View rb = radioGroup.findViewById(checked);
                    String chosenAction = rb != null && rb.getTag() != null
                            ? rb.getTag().toString() : LaunchItem.MEDIA_PLAY;

                    if (editPosition >= 0 && editPosition < launchQueue.size() && existing != null) {
                        existing.setMediaAction(chosenAction);
                        existing.setTargetPackage(selectedPkg[0]);
                        existing.setTargetAppName(selectedName[0]);
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createMediaKey(
                                chosenAction, selectedPkg[0], selectedName[0], 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void updateMediaTargetButtonText(Button btn, String pkg, String name) {
        if (LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS.equals(pkg)) {
            btn.setText("自動鎖定前一個啟動的 App（點擊變更）");
        } else if (pkg == null || pkg.isEmpty()) {
            btn.setText("不指定（全域媒體按鍵）");
        } else {
            String label = (name == null || name.isEmpty()) ? pkg : name;
            btn.setText(label + " (" + pkg + ")");
        }
    }

    private void showMediaTargetPickerDialog(PlayerSelectedCallback callback) {
        Context ctx = getContext();
        if (ctx == null) return;
        List<AppPickerAdapter.AppEntry> apps = loadLaunchableApps();
        String[] labels = new String[apps.size() + 2];
        labels[0] = "自動鎖定前一個啟動的 App（推薦）";
        labels[1] = "不指定（發送全域媒體按鍵）";
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 2] = apps.get(i).appName + " (" + apps.get(i).packageName + ")";
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("選擇接收媒體按鍵的目標播放器")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        callback.onSelected(LaunchItem.MEDIA_TARGET_AUTO_PREVIOUS, "");
                    } else if (which == 1) {
                        callback.onSelected("", "");
                    } else {
                        AppPickerAdapter.AppEntry entry = apps.get(which - 2);
                        callback.onSelected(entry.packageName, entry.appName);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showPlaylistSearchConfigDialog(int editPosition, @Nullable LaunchItem existing) {
        Context ctx = getContext();
        if (ctx == null) return;

        LinearLayout container = new LinearLayout(ctx);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad / 2);

        TextView tvQueryLabel = new TextView(ctx);
        tvQueryLabel.setText("歌單名稱或搜尋關鍵字：");
        EditText etQuery = new EditText(ctx);
        etQuery.setHint("例如：我喜歡的音樂、周杰倫");
        etQuery.setSingleLine(true);
        if (existing != null) {
            etQuery.setText(existing.getSearchQuery());
        }

        TextView tvPlayerLabel = new TextView(ctx);
        tvPlayerLabel.setText("目標播放器：");
        tvPlayerLabel.setPadding(0, pad, 0, 4);

        final String[] selectedPkg = new String[]{existing != null ? existing.getTargetPackage() : ""};
        final String[] selectedName = new String[]{existing != null ? existing.getTargetAppName() : ""};

        Button btnPickPlayer = new MaterialButton(ctx);
        if (selectedPkg[0].isEmpty()) {
            btnPickPlayer.setText("系統預設（點擊指定 App）");
        } else {
            String label = selectedName[0].isEmpty() ? selectedPkg[0] : selectedName[0];
            btnPickPlayer.setText(label + " (" + selectedPkg[0] + ")");
        }
        btnPickPlayer.setOnClickListener(v -> showSinglePlayerPickerDialog((pkg, name) -> {
            selectedPkg[0] = pkg;
            selectedName[0] = name;
            if (pkg.isEmpty()) {
                btnPickPlayer.setText("系統預設（點擊指定 App）");
            } else {
                btnPickPlayer.setText(name + " (" + pkg + ")");
            }
        }));

        container.addView(tvQueryLabel);
        container.addView(etQuery);
        container.addView(tvPlayerLabel);
        container.addView(btnPickPlayer);

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(editPosition >= 0 ? "編輯播放指定歌單 / 關鍵字" : "播放指定歌單 / 關鍵字")
                .setView(container)
                .setPositiveButton(editPosition >= 0 ? "儲存" : "加入序列", (d, w) -> {
                    String query = etQuery.getText().toString().trim();
                    if (query.isEmpty()) {
                        Toast.makeText(ctx, "請輸入歌單名稱或關鍵字", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (editPosition >= 0 && editPosition < launchQueue.size() && existing != null) {
                        existing.setSearchQuery(query);
                        existing.setTargetPackage(selectedPkg[0]);
                        existing.setTargetAppName(selectedName[0]);
                        PrefsManager.saveLaunchQueue(ctx, launchQueue);
                        queueAdapter.notifyItemChanged(editPosition);
                    } else {
                        appendQueueItem(LaunchItem.createPlaylistSearch(
                                query, selectedPkg[0], selectedName[0], 2));
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private interface PlayerSelectedCallback {
        void onSelected(String pkg, String name);
    }

    private void showSinglePlayerPickerDialog(PlayerSelectedCallback callback) {
        Context ctx = getContext();
        if (ctx == null) return;
        List<AppPickerAdapter.AppEntry> apps = loadLaunchableApps();
        String[] labels = new String[apps.size() + 1];
        labels[0] = "系統預設（不指定播放器）";
        for (int i = 0; i < apps.size(); i++) {
            labels[i + 1] = apps.get(i).appName + " (" + apps.get(i).packageName + ")";
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle("選擇目標播放器")
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        callback.onSelected("", "");
                    } else {
                        AppPickerAdapter.AppEntry entry = apps.get(which - 1);
                        callback.onSelected(entry.packageName, entry.appName);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private List<AppPickerAdapter.AppEntry> loadLaunchableApps() {
        Context ctx = getContext();
        if (ctx == null) return Collections.emptyList();
        PackageManager pm = ctx.getPackageManager();
        Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);

        List<ResolveInfo> resolveInfos = pm.queryIntentActivities(mainIntent, 0);
        List<AppPickerAdapter.AppEntry> entries = new ArrayList<>();
        Set<String> seenPackages = new HashSet<>();

        for (ResolveInfo ri : resolveInfos) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || seenPackages.contains(pkg)) continue;
            seenPackages.add(pkg);

            ApplicationInfo appInfo = ri.activityInfo.applicationInfo;
            boolean isSystem = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            String label = ri.loadLabel(pm).toString();
            entries.add(new AppPickerAdapter.AppEntry(pkg, label, ri.loadIcon(pm), isSystem));
        }

        Collections.sort(entries, (a, b) -> a.appName.compareToIgnoreCase(b.appName));
        return entries;
    }

    private void triggerHapticFeedback() {
        Context ctx = getContext();
        if (ctx == null) return;
        try {
            Vibrator vibrator = (Vibrator) ctx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createOneShot(35, VibrationEffect.DEFAULT_AMPLITUDE));
                } else {
                    //noinspection deprecation
                    vibrator.vibrate(35);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static int waitSecondsToChipId(int sec) {
        switch (sec) {
            case 1: return R.id.chipWait1;
            case 3: return R.id.chipWait3;
            case 5: return R.id.chipWait5;
            case 10: return R.id.chipWait10;
            case 2:
            default: return R.id.chipWait2;
        }
    }

    private static int chipIdToWaitSeconds(int chipId) {
        if (chipId == R.id.chipWait1) return 1;
        if (chipId == R.id.chipWait3) return 3;
        if (chipId == R.id.chipWait5) return 5;
        if (chipId == R.id.chipWait10) return 10;
        return 2;
    }

    private static String joinStrings(List<String> list, String sep) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < list.size(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(list.get(i));
        }
        return sb.toString();
    }

    // endregion
}
