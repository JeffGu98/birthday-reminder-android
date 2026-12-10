package com.shukun.birthdayreminder;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.DatePicker;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.shukun.birthdayreminder.alarm.ReminderScheduler;
import com.shukun.birthdayreminder.data.BirthdayBackupService;
import com.shukun.birthdayreminder.data.BirthdayRepository;
import com.shukun.birthdayreminder.data.ReminderPreferences;
import com.shukun.birthdayreminder.lunar.LunarCalendarService;
import com.shukun.birthdayreminder.lunar.LunarDate;
import com.shukun.birthdayreminder.model.BirthdayPerson;
import com.shukun.birthdayreminder.notify.NotificationHelper;
import com.shukun.birthdayreminder.ui.HomeCards;
import com.shukun.birthdayreminder.ui.Views;
import com.shukun.birthdayreminder.update.UpdateInfo;
import com.shukun.birthdayreminder.update.UpdateInstallerActivity;
import com.shukun.birthdayreminder.update.UpdateManager;
import com.shukun.birthdayreminder.update.UpdateNotificationHelper;
import com.shukun.birthdayreminder.update.UpdatePreferences;
import com.shukun.birthdayreminder.update.UpdateScheduler;
import com.shukun.birthdayreminder.util.AdvanceReminderDays;
import com.shukun.birthdayreminder.util.BirthdayInfo;
import com.shukun.birthdayreminder.util.NoteText;
import com.shukun.birthdayreminder.util.ReminderTime;
import com.shukun.birthdayreminder.util.SolarDate;
import com.shukun.birthdayreminder.util.SolarDateRules;
import com.shukun.birthdayreminder.util.ZodiacSign;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class MainActivity extends Activity {
    private static final int REQUEST_NOTIFICATIONS = 1001;
    private static final int REQUEST_EXPORT_BACKUP = 1002;
    private static final int REQUEST_IMPORT_BACKUP = 1003;

    private BirthdayRepository repository;
    private BirthdayBackupService backupService;
    private ReminderScheduler scheduler;
    private LunarCalendarService lunarService;

    private TextView headerSummary;
    private TextView settingsButton;
    private LinearLayout alertSlot;
    private LinearLayout searchBar;
    private EditText searchInput;
    private TextView clearSearchButton;
    private TextView sectionTitle;
    private LinearLayout listContainer;
    private TextView footerNote;
    private AlertDialog settingsDialog;

    private String searchQuery = "";
    private List<PersonBirthdayStatus> cachedStatuses = new ArrayList<>();

    private final HomeCards.Listener homeCardsListener = new HomeCards.Listener() {
        @Override public boolean hasNotificationPermission() { return MainActivity.this.hasNotificationPermission(); }
        @Override public boolean canScheduleExact() { return scheduler.canScheduleExact(); }
        @Override public void requestNotificationPermission() { MainActivity.this.requestNotificationPermission(); }
        @Override public void openExactAlarmSettings() { MainActivity.this.openExactAlarmSettings(); }
        @Override public void chooseBackupDestination() { MainActivity.this.chooseBackupDestination(); }
        @Override public void chooseBackupFile() { MainActivity.this.chooseBackupFile(); }
        @Override public void checkForUpdates(Button button) { MainActivity.this.checkForUpdates(button); }
        @Override public void renderHome() { refreshAll(); }
        @Override public ReminderTime reminderTime() { return ReminderPreferences.get(MainActivity.this); }
        @Override public Set<Integer> advanceDays() { return ReminderPreferences.getAdvanceDays(MainActivity.this); }
        @Override public void updateAdvanceDays(Set<Integer> days) {
            ReminderPreferences.setAdvanceDays(MainActivity.this, days);
            refreshHeaderAndAlerts();
            refreshFooter();
            rescheduleAndNotifyNext("已更新提前提醒");
        }
        @Override public void chooseReminderTime() { MainActivity.this.chooseReminderTime(); }
        @Override public void testReminderIn5Seconds() { MainActivity.this.testReminderIn5Seconds(); }
        @Override public void openAppSettings() { MainActivity.this.openAppSettings(); }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);

        repository = new BirthdayRepository(this);
        backupService = new BirthdayBackupService();
        scheduler = new ReminderScheduler(this);
        lunarService = new LunarCalendarService();
        NotificationHelper.createChannel(this);
        initializeUpdatesSafely();
        buildScaffold();
        refreshAll();
    }

    private void initializeUpdatesSafely() {
        try {
            UpdateNotificationHelper.createChannel(this);
            UpdateManager.cleanupInstalledUpdate(this);
            UpdateScheduler.schedule(this);
        } catch (RuntimeException error) {
            Log.e("BirthdayUpdates", "Unable to initialize app updates", error);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (repository != null) {
            refreshAll();
            runInBackground(scheduler::rescheduleAll);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            refreshHeaderAndAlerts();
            refreshSettingsDialogIfOpen();
            runInBackground(scheduler::rescheduleAll);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQUEST_EXPORT_BACKUP) {
            exportBackup(uri);
        } else if (requestCode == REQUEST_IMPORT_BACKUP) {
            importBackup(uri);
        }
    }

    private void buildScaffold() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.window_background));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        // --- Compact Top Header ---
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Views.dp(this, 20), Views.dp(this, 22), Views.dp(this, 20), Views.dp(this, 10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = Views.text(this, "双历生日提醒", 26, getColor(R.color.text_primary), Typeface.BOLD);
        titleCol.addView(title);

        headerSummary = Views.text(this, "", 12, getColor(R.color.text_secondary), Typeface.NORMAL);
        titleCol.addView(headerSummary, Views.marginParams(this, 0, 3, 0, 0));
        header.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        settingsButton = Views.actionButton(this, "设置");
        settingsButton.setMinWidth(Views.dp(this, 74));
        settingsButton.setMinHeight(Views.dp(this, 38));
        settingsButton.setPadding(Views.dp(this, 14), Views.dp(this, 7), Views.dp(this, 14), Views.dp(this, 7));
        settingsButton.setContentDescription("打开提醒时间、备份与更新设置");
        settingsButton.setOnClickListener(view -> showSettingsDialog());
        header.addView(settingsButton);
        page.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- Conditional Smart Alert Slot (permissions / ready update) ---
        alertSlot = new LinearLayout(this);
        alertSlot.setOrientation(LinearLayout.VERTICAL);
        alertSlot.setPadding(Views.dp(this, 20), 0, Views.dp(this, 20), Views.dp(this, 8));
        alertSlot.setVisibility(View.GONE);
        page.addView(alertSlot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // --- Search Bar ---
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setBackgroundResource(R.drawable.bg_card);
        searchBar.setPadding(Views.dp(this, 14), Views.dp(this, 4), Views.dp(this, 10), Views.dp(this, 4));

        searchInput = new EditText(this);
        searchInput.setHint("搜索姓名或备注…");
        searchInput.setTextSize(14);
        searchInput.setTextColor(getColor(R.color.text_primary));
        searchInput.setHintTextColor(getColor(R.color.text_secondary));
        searchInput.setSingleLine(true);
        searchInput.setBackground(null);
        searchInput.setPadding(0, Views.dp(this, 8), 0, Views.dp(this, 8));
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                searchQuery = s == null ? "" : s.toString();
                clearSearchButton.setVisibility(searchQuery.isEmpty() ? View.GONE : View.VISIBLE);
                renderListOnly();
            }
        });
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        clearSearchButton = Views.text(this, "✕", 15, getColor(R.color.text_secondary), Typeface.BOLD);
        clearSearchButton.setPadding(Views.dp(this, 10), Views.dp(this, 6), Views.dp(this, 8), Views.dp(this, 6));
        clearSearchButton.setVisibility(View.GONE);
        clearSearchButton.setOnClickListener(view -> searchInput.setText(""));
        searchBar.addView(clearSearchButton);

        LinearLayout.LayoutParams searchLp = Views.marginParams(this, 20, 2, 20, 10);
        page.addView(searchBar, searchLp);

        // --- Scrollable Birthday List ---
        ScrollView pageScroll = new ScrollView(this);
        pageScroll.setFillViewport(true);
        pageScroll.setClipToPadding(false);

        LinearLayout scrollContent = new LinearLayout(this);
        scrollContent.setOrientation(LinearLayout.VERTICAL);
        scrollContent.setPadding(Views.dp(this, 20), Views.dp(this, 4), Views.dp(this, 20), Views.dp(this, 96));

        sectionTitle = Views.text(this, "生日列表", 16, getColor(R.color.text_primary), Typeface.BOLD);
        scrollContent.addView(sectionTitle, Views.marginParams(this, 0, 2, 0, 10));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollContent.addView(listContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        footerNote = Views.text(this, "", 12, getColor(R.color.text_secondary), Typeface.NORMAL);
        footerNote.setLineSpacing(0, 1.2f);
        scrollContent.addView(footerNote, Views.marginParams(this, 2, 8, 2, 0));

        pageScroll.addView(scrollContent, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        page.addView(pageScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // --- Floating Add Button (FAB) ---
        TextView fab = new TextView(this);
        fab.setText("＋");
        fab.setTextSize(28);
        fab.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        fab.setTextColor(Color.WHITE);
        fab.setGravity(Gravity.CENTER);
        fab.setContentDescription("添加生日");
        GradientDrawable fabBg = new GradientDrawable();
        fabBg.setShape(GradientDrawable.OVAL);
        fabBg.setColor(getColor(R.color.primary));
        fab.setBackground(fabBg);
        fab.setElevation(Views.dp(this, 6));
        fab.setOnClickListener(view -> showAddDialog());

        FrameLayout.LayoutParams fabLp = new FrameLayout.LayoutParams(
                Views.dp(this, 58), Views.dp(this, 58));
        fabLp.gravity = Gravity.BOTTOM | Gravity.END;
        fabLp.setMargins(0, 0, Views.dp(this, 20), Views.dp(this, 22));
        root.addView(fab, fabLp);

        setContentView(root);
    }

    private void refreshAll() {
        List<BirthdayPerson> people = repository.getAll();
        cachedStatuses = buildBirthdayStatuses(people, System.currentTimeMillis());
        searchBar.setVisibility(people.isEmpty() ? View.GONE : View.VISIBLE);
        refreshHeaderAndAlerts();
        renderListOnly();
        refreshFooter();
    }

    private void refreshHeaderAndAlerts() {
        ReminderTime time = ReminderPreferences.get(this);
        Set<Integer> advanceDays = ReminderPreferences.getAdvanceDays(this);
        headerSummary.setText("v" + BuildConfig.VERSION_NAME + "  ·  每天 "
                + time.format() + "  ·  " + AdvanceReminderDays.formatSummary(advanceDays));

        boolean needsPermission = !hasNotificationPermission() || !scheduler.canScheduleExact();
        settingsButton.setText(needsPermission ? "设置 !" : "设置");
        settingsButton.setTextColor(getColor(needsPermission ? R.color.warning : R.color.primary));

        alertSlot.removeAllViews();
        if (needsPermission) {
            alertSlot.addView(HomeCards.permissionCard(this, homeCardsListener),
                    Views.marginParams(this, 0, 0, 0, 6));
        }
        checkReadyUpdateBanner();
        alertSlot.setVisibility(alertSlot.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    private void checkReadyUpdateBanner() {
        long downloadId = UpdatePreferences.downloadId(this);
        if (downloadId <= 0 || !UpdatePreferences.isVerified(this)) return;
        new Thread(() -> {
            int status = UpdateManager.downloadStatus(this, downloadId);
            if (status != DownloadManager.STATUS_SUCCESSFUL) return;
            String version = UpdatePreferences.downloadVersion(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                LinearLayout bar = new LinearLayout(this);
                bar.setOrientation(LinearLayout.HORIZONTAL);
                bar.setGravity(Gravity.CENTER_VERTICAL);
                bar.setPadding(Views.dp(this, 14), Views.dp(this, 10), Views.dp(this, 14), Views.dp(this, 10));
                bar.setBackgroundResource(R.drawable.bg_permission_ok);
                TextView msg = Views.text(this, "新版本 " + version + " 已就绪", 13,
                        getColor(R.color.success), Typeface.BOLD);
                bar.addView(msg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                Button install = Views.compactButton(this, "立即安装");
                install.setOnClickListener(v -> startActivity(
                        new Intent(this, UpdateInstallerActivity.class)
                                .putExtra(UpdateInstallerActivity.EXTRA_DOWNLOAD_ID, downloadId)));
                bar.addView(install);
                alertSlot.addView(bar, Views.marginParams(this, 0, 0, 0, 6));
                alertSlot.setVisibility(View.VISIBLE);
            });
        }, "birthday-home-update-check").start();
    }

    private void refreshFooter() {
        ReminderTime reminderTime = ReminderPreferences.get(this);
        Set<Integer> advanceDays = ReminderPreferences.getAdvanceDays(this);
        footerNote.setText("说明：提醒时间为设备所在时区的 " + reminderTime.format()
                + "（" + AdvanceReminderDays.formatSummary(advanceDays)
                + "）。2 月 29 日在非闰年按 2 月 28 日提醒；农历三十遇小月按廿九提醒。");
    }

    private void renderListOnly() {
        listContainer.removeAllViews();
        int totalCount = cachedStatuses.size();
        if (totalCount == 0) {
            sectionTitle.setText("生日列表  ·  0");
            listContainer.addView(buildEmptyState("还没有生日", "点击右下角「＋」添加姓名与公历出生日期，农历与星座会自动换算。"),
                    Views.marginParams(this, 0, 0, 0, 14));
            return;
        }

        List<PersonBirthdayStatus> filtered = new ArrayList<>();
        for (PersonBirthdayStatus status : cachedStatuses) {
            if (BirthdayInfo.matchesQuery(status.person, searchQuery)) {
                filtered.add(status);
            }
        }

        if (searchQuery.trim().isEmpty()) {
            sectionTitle.setText("生日列表  ·  " + totalCount);
        } else {
            sectionTitle.setText("搜索结果  ·  " + filtered.size() + " / " + totalCount);
        }

        if (filtered.isEmpty()) {
            listContainer.addView(buildEmptyState("没有匹配的记录", "换个姓名或备注关键词试试。"),
                    Views.marginParams(this, 0, 0, 0, 14));
            return;
        }

        for (PersonBirthdayStatus status : filtered) {
            listContainer.addView(buildPersonCard(status), Views.marginParams(this, 0, 0, 0, 14));
        }
    }

    private void showSettingsDialog() {
        if (settingsDialog != null && settingsDialog.isShowing()) {
            settingsDialog.dismiss();
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Views.dp(this, 16), Views.dp(this, 12), Views.dp(this, 16), Views.dp(this, 12));

        body.addView(HomeCards.reminderTimeCard(this, homeCardsListener),
                Views.marginParams(this, 0, 0, 0, 14));
        body.addView(HomeCards.permissionCard(this, homeCardsListener),
                Views.marginParams(this, 0, 0, 0, 14));
        body.addView(HomeCards.backupCard(this, homeCardsListener),
                Views.marginParams(this, 0, 0, 0, 14));
        body.addView(HomeCards.updateCard(this, homeCardsListener),
                Views.marginParams(this, 0, 0, 0, 4));

        scroll.addView(body, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        settingsDialog = new AlertDialog.Builder(this)
                .setTitle("设置与备份")
                .setView(scroll)
                .setPositiveButton("完成", null)
                .create();
        settingsDialog.show();
    }

    private void refreshSettingsDialogIfOpen() {
        if (settingsDialog != null && settingsDialog.isShowing()) {
            showSettingsDialog();
        }
    }

    private View buildEmptyState(String titleText, String bodyText) {
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(Views.dp(this, 24), Views.dp(this, 34), Views.dp(this, 24), Views.dp(this, 34));
        empty.setBackgroundResource(R.drawable.bg_card);

        TextView cake = Views.text(this, "🎂", 36, getColor(R.color.text_primary), Typeface.NORMAL);
        empty.addView(cake);
        TextView title = Views.text(this, titleText, 17, getColor(R.color.text_primary), Typeface.BOLD);
        empty.addView(title, Views.marginParams(this, 0, 8, 0, 4));
        TextView body = Views.text(this, bodyText, 13,
                getColor(R.color.text_secondary), Typeface.NORMAL);
        body.setGravity(Gravity.CENTER);
        empty.addView(body);
        return empty;
    }

    private void chooseBackupDestination() {
        Calendar now = Calendar.getInstance();
        String fileName = String.format(Locale.CHINA,
                "生日管家备份-%04d%02d%02d.json",
                now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1,
                now.get(Calendar.DAY_OF_MONTH));
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, fileName);
        startActivityForResult(intent, REQUEST_EXPORT_BACKUP);
    }

    private void chooseBackupFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        startActivityForResult(intent, REQUEST_IMPORT_BACKUP);
    }

    private void exportBackup(Uri destination) {
        List<BirthdayPerson> snapshot = repository.getAll();
        new Thread(() -> {
            try {
                backupService.write(this, destination, snapshot);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this,
                            "已导出 " + snapshot.size() + " 人，卸载后备份文件仍会保留",
                            Toast.LENGTH_LONG).show();
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this,
                            "导出失败：" + readableError(error), Toast.LENGTH_LONG).show();
                });
            }
        }, "birthday-backup-export").start();
    }

    private void importBackup(Uri source) {
        new Thread(() -> {
            try {
                List<BirthdayBackupService.BackupPerson> people = backupService.read(this, source);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (people.isEmpty()) {
                        Toast.makeText(this, "备份文件中没有生日记录", Toast.LENGTH_LONG).show();
                    } else {
                        if (settingsDialog != null && settingsDialog.isShowing()) {
                            settingsDialog.dismiss();
                        }
                        new ImportSession(people).continueImport();
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    Toast.makeText(this,
                            "导入失败：" + readableError(error), Toast.LENGTH_LONG).show();
                });
            }
        }, "birthday-backup-import").start();
    }

    private String readableError(Exception error) {
        String message = error.getMessage();
        return message == null || message.trim().isEmpty() ? "文件无法处理" : message;
    }

    private void checkForUpdates(Button button) {
        button.setEnabled(false);
        button.setText("正在检查…");
        UpdateManager.checkAsync(this, (update, error) -> runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            button.setEnabled(true);
            button.setText("立即检查更新");
            if (error != null) {
                Toast.makeText(this, "检查失败，请确认网络正常后重试", Toast.LENGTH_LONG).show();
                return;
            }
            if (update == null) {
                Toast.makeText(this, "当前已经是最新版本", Toast.LENGTH_SHORT).show();
                return;
            }
            handleAvailableUpdate(update);
        }));
    }

    private void handleAvailableUpdate(UpdateInfo update) {
        if (!UpdatePreferences.autoDownload(this)) {
            UpdateNotificationHelper.showAvailable(this, update);
            new AlertDialog.Builder(this)
                    .setTitle("发现新版本 " + update.version)
                    .setMessage(update.notes.isEmpty() ? "可以前往 GitHub 下载新版。" : update.notes)
                    .setNegativeButton("以后再说", null)
                    .setPositiveButton("打开发布页", (dialog, which) ->
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl))))
                    .show();
            return;
        }
        try {
            UpdateManager.download(this, update);
            UpdateNotificationHelper.showDownloading(this, update.version);
            Toast.makeText(this, "已开始下载版本 " + update.version, Toast.LENGTH_LONG).show();
            refreshHeaderAndAlerts();
            refreshSettingsDialogIfOpen();
        } catch (Exception error) {
            Toast.makeText(this, "无法自动下载：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private List<PersonBirthdayStatus> buildBirthdayStatuses(
            List<BirthdayPerson> people, long nowMillis) {
        long birthdayReference = SolarDateRules.justBeforeTodayMillis(nowMillis);
        List<PersonBirthdayStatus> statuses = new ArrayList<>();
        for (BirthdayPerson person : people) {
            SolarDate nextSolar = SolarDateRules.nextBirthday(
                    person.birthMonth, person.birthDay, birthdayReference);
            SolarDate nextLunar = null;
            try {
                nextLunar = lunarService.nextLunarBirthday(
                        new LunarDate(person.lunarMonth, person.lunarDay,
                                person.lunarLeapMonth, 1), birthdayReference);
            } catch (IllegalStateException ignored) {
                // Solar fallback remains reliable.
            }
            SolarDate nearest;
            if (person.solarEnabled && person.lunarEnabled) {
                nearest = nextLunar != null && nextLunar.compareTo(nextSolar) < 0 ? nextLunar : nextSolar;
            } else if (person.lunarEnabled && nextLunar != null) {
                nearest = nextLunar;
            } else {
                nearest = nextSolar;
            }
            statuses.add(new PersonBirthdayStatus(
                    person, nextSolar, nextLunar,
                    SolarDateRules.daysUntil(nearest, nowMillis)));
        }
        statuses.sort(Comparator
                .comparingInt((PersonBirthdayStatus status) -> status.daysUntil)
                .thenComparing(status -> status.person.name));
        return statuses;
    }

    private String formatNextReminderText(PersonBirthdayStatus status, BirthdayPerson person) {
        if (!person.enabled) {
            return "提醒已暂停";
        }
        String timeLabel = "  " + ReminderPreferences.get(this).format();
        if (person.solarEnabled && person.lunarEnabled) {
            if (status.nextLunar == null) {
                return "下次公历  " + status.nextSolar + timeLabel + "\n农历日期暂时无法计算";
            } else if (status.nextSolar.equals(status.nextLunar)) {
                return "下次提醒  " + status.nextSolar + timeLabel + "（双历同日）";
            } else {
                return "下次公历  " + status.nextSolar + timeLabel
                        + "\n下次农历  " + status.nextLunar + timeLabel;
            }
        } else if (person.lunarEnabled) {
            return status.nextLunar == null
                    ? "农历日期暂时无法计算"
                    : "下次农历  " + status.nextLunar + timeLabel + "（仅农历）";
        } else {
            return "下次公历  " + status.nextSolar + timeLabel + "（仅公历）";
        }
    }

    private View buildPersonCard(PersonBirthdayStatus status) {
        final BirthdayPerson[] holder = new BirthdayPerson[]{status.person};
        BirthdayPerson person = holder[0];
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.bg_card);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = Views.text(this, person.name, 20, getColor(R.color.text_primary), Typeface.BOLD);
        top.addView(name, Views.wrapParams(Gravity.CENTER_VERTICAL));

        int upcomingAge = BirthdayInfo.upcomingAge(person.birthYear, status.nextSolar);
        if (upcomingAge > 0) {
            TextView ageTag = Views.text(this, "满" + upcomingAge + "岁", 12,
                    getColor(R.color.primary), Typeface.BOLD);
            ageTag.setBackgroundResource(R.drawable.bg_action_button);
            ageTag.setPadding(Views.dp(this, 8), Views.dp(this, 3), Views.dp(this, 8), Views.dp(this, 3));
            LinearLayout.LayoutParams ageLp = Views.wrapParams(Gravity.CENTER_VERTICAL);
            ageLp.leftMargin = Views.dp(this, 8);
            top.addView(ageTag, ageLp);
        }

        View topSpacer = new View(this);
        top.addView(topSpacer, new LinearLayout.LayoutParams(0, 1, 1));

        TextView next = Views.text(this, formatNextReminderText(status, person), 13,
                getColor(person.enabled ? R.color.primary : R.color.text_secondary), Typeface.BOLD);
        next.setLineSpacing(0, 1.25f);

        Switch enabled = new Switch(this);
        enabled.setContentDescription("启用或暂停" + person.name + "的生日提醒");
        enabled.setChecked(person.enabled);
        enabled.setOnCheckedChangeListener((button, checked) -> {
            BirthdayPerson updated = holder[0].withEnabled(checked);
            holder[0] = updated;
            repository.upsert(updated);
            // Update next-reminder label immediately in place without jarring full-page redraw
            next.setText(formatNextReminderText(status, updated));
            next.setTextColor(getColor(updated.enabled ? R.color.primary : R.color.text_secondary));
            runInBackground(() -> {
                if (checked) scheduler.schedulePerson(updated);
                else scheduler.cancelPerson(updated.id);
            });
        });
        top.addView(enabled);
        card.addView(top);

        LunarDate birthLunar = lunarService.solarToLunar(
                person.birthYear, person.birthMonth, person.birthDay);
        String zodiac = ZodiacSign.signName(person.birthMonth, person.birthDay);
        String animal = BirthdayInfo.chineseZodiac(birthLunar.extendedYear);
        String solarText = String.format(Locale.CHINA, "公历  %04d年%02d月%02d日  ·  %s  ·  属%s",
                person.birthYear, person.birthMonth, person.birthDay, zodiac, animal);
        String lunarText = "农历  " + lunarService.format(birthLunar, true);
        card.addView(Views.text(this, solarText, 14, getColor(R.color.text_secondary), Typeface.NORMAL),
                Views.marginParams(this, 0, 8, 0, 3));
        card.addView(Views.text(this, lunarText, 14, getColor(R.color.text_secondary), Typeface.NORMAL));

        if (!person.note.isEmpty()) {
            TextView note = Views.text(this, "备注  " + NoteText.preview(person.note, 10) + "  ›", 13,
                    getColor(R.color.primary), Typeface.BOLD);
            note.setSingleLine(true);
            note.setContentDescription("查看" + person.name + "的完整备注");
            note.setOnClickListener(view -> showNoteDialog(holder[0]));
            card.addView(note, Views.marginParams(this, 0, 8, 0, 0));
        }

        View divider = new View(this);
        divider.setBackgroundColor(getColor(R.color.divider));
        LinearLayout.LayoutParams dividerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Views.dp(this, 1));
        dividerParams.topMargin = Views.dp(this, 12);
        dividerParams.bottomMargin = Views.dp(this, 10);
        card.addView(divider, dividerParams);

        card.addView(next);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.BOTTOM);

        TextView edit = Views.actionButton(this, "修改");
        edit.setMinWidth(Views.dp(this, 72));
        edit.setOnClickListener(view -> showPersonEditor(holder[0]));
        actions.addView(edit);

        TextView editNote = Views.actionButton(this, "备注");
        editNote.setMinWidth(Views.dp(this, 72));
        editNote.setContentDescription((person.note.isEmpty() ? "添加" : "修改")
                + person.name + "的备注");
        editNote.setOnClickListener(view -> showNoteEditor(holder[0]));
        LinearLayout.LayoutParams noteParams = Views.wrapParams(Gravity.BOTTOM);
        noteParams.leftMargin = Views.dp(this, 8);
        actions.addView(editNote, noteParams);

        View actionSpacer = new View(this);
        actions.addView(actionSpacer, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1));

        LinearLayout deleteColumn = new LinearLayout(this);
        deleteColumn.setOrientation(LinearLayout.VERTICAL);
        deleteColumn.setGravity(Gravity.CENTER_HORIZONTAL);

        String countdownText = status.daysUntil == 0
                ? "今天生日 🎂"
                : "还有 " + status.daysUntil + " 天";
        TextView countdown = Views.text(this, countdownText, 12,
                getColor(status.daysUntil == 0 ? R.color.success : R.color.primary), Typeface.BOLD);
        countdown.setGravity(Gravity.CENTER);
        deleteColumn.addView(countdown, Views.marginParams(this, 0, 0, 0, 3));

        TextView delete = Views.actionButton(this, "删除");
        delete.setMinWidth(Views.dp(this, 72));
        delete.setOnClickListener(view -> confirmDelete(holder[0]));
        deleteColumn.addView(delete);
        actions.addView(deleteColumn);
        card.addView(actions, Views.marginParams(this, 0, 6, 0, 0));
        return card;
    }

    private static final class PersonBirthdayStatus {
        final BirthdayPerson person;
        final SolarDate nextSolar;
        final SolarDate nextLunar;
        final int daysUntil;

        PersonBirthdayStatus(BirthdayPerson person, SolarDate nextSolar,
                             SolarDate nextLunar, int daysUntil) {
            this.person = person;
            this.nextSolar = nextSolar;
            this.nextLunar = nextLunar;
            this.daysUntil = daysUntil;
        }
    }

    private final class ImportSession {
        private final List<BirthdayBackupService.BackupPerson> entries;
        private int index;
        private int imported;
        private int skipped;

        ImportSession(List<BirthdayBackupService.BackupPerson> entries) {
            this.entries = entries;
        }

        void continueImport() {
            while (index < entries.size()) {
                BirthdayBackupService.BackupPerson incoming = entries.get(index++);
                BirthdayPerson existing = repository.findByName(incoming.name);
                if (existing == null) {
                    saveIncoming(incoming, incoming.name, UUID.randomUUID().toString());
                    imported++;
                } else {
                    showConflict(incoming, existing);
                    return;
                }
            }
            finishImport();
        }

        private void showConflict(BirthdayBackupService.BackupPerson incoming,
                                  BirthdayPerson existing) {
            String currentDate = String.format(Locale.CHINA, "%04d-%02d-%02d",
                    existing.birthYear, existing.birthMonth, existing.birthDay);
            String incomingDate = String.format(Locale.CHINA, "%04d-%02d-%02d",
                    incoming.birthYear, incoming.birthMonth, incoming.birthDay);
            AlertDialog dialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle("发现同名人员：“" + incoming.name + "”")
                    .setMessage("现有生日：" + currentDate + "\n导入生日：" + incomingDate
                            + "\n\n请选择如何处理这条记录。")
                    .setPositiveButton("覆盖原记录", (ignored, which) -> {
                        saveIncoming(incoming, existing.name, existing.id);
                        imported++;
                        continueImport();
                    })
                    .setNeutralButton("修改导入姓名", (ignored, which) ->
                            showRenameDialog(incoming, existing))
                    .setNegativeButton("跳过", (ignored, which) -> {
                        skipped++;
                        continueImport();
                    })
                    .create();
            dialog.setOnCancelListener(ignored -> {
                skipped++;
                continueImport();
            });
            dialog.show();
        }

        private void showRenameDialog(BirthdayBackupService.BackupPerson incoming,
                                      BirthdayPerson existing) {
            EditText input = new EditText(MainActivity.this);
            input.setSingleLine(true);
            input.setText(incoming.name + "（导入）");
            input.setSelectAllOnFocus(true);
            int padding = Views.dp(MainActivity.this, 22);
            input.setPadding(padding, Views.dp(MainActivity.this, 6), padding, 0);

            AlertDialog renameDialog = new AlertDialog.Builder(MainActivity.this)
                    .setTitle("修改导入姓名")
                    .setMessage("输入一个没有在当前列表中使用的姓名或称呼。")
                    .setView(input)
                    .setNegativeButton("返回", null)
                    .setPositiveButton("确认导入", null)
                    .create();
            renameDialog.setOnShowListener(ignored -> {
                renameDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                    String renamed = input.getText().toString().trim();
                    if (renamed.isEmpty()) {
                        input.setError("请输入姓名或称呼");
                        return;
                    }
                    if (renamed.length() > 80) {
                        input.setError("姓名或称呼不能超过 80 个字符");
                        return;
                    }
                    if (repository.findByName(renamed) != null) {
                        input.setError("这个名字仍然已存在，请换一个名字");
                        return;
                    }
                    saveIncoming(incoming, renamed, UUID.randomUUID().toString());
                    imported++;
                    renameDialog.dismiss();
                    continueImport();
                });
                renameDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(view -> {
                    renameDialog.dismiss();
                    showConflict(incoming, existing);
                });
            });
            renameDialog.setOnCancelListener(ignored -> showConflict(incoming, existing));
            renameDialog.show();
        }

        private void saveIncoming(BirthdayBackupService.BackupPerson incoming,
                                  String name, String id) {
            LunarDate lunar = lunarService.solarToLunar(
                    incoming.birthYear, incoming.birthMonth, incoming.birthDay);
            repository.upsert(new BirthdayPerson(
                    id, name,
                    incoming.birthYear, incoming.birthMonth, incoming.birthDay,
                    lunar.month, lunar.day, lunar.leapMonth,
                    incoming.note,
                    incoming.enabled,
                    incoming.solarEnabled,
                    incoming.lunarEnabled));
        }

        private void finishImport() {
            refreshAll();
            runInBackground(scheduler::rescheduleAll);
            Toast.makeText(MainActivity.this,
                    "导入完成：已导入或更新 " + imported + " 人，跳过 " + skipped + " 人",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showAddDialog() {
        showPersonEditor(null);
    }

    private void showPersonEditor(BirthdayPerson existing) {
        boolean editing = existing != null;
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Views.dp(this, 24), Views.dp(this, 8), Views.dp(this, 24), 0);

        TextView nameLabel = Views.text(this, "姓名", 13, getColor(R.color.text_secondary), Typeface.BOLD);
        form.addView(nameLabel);
        EditText nameInput = new EditText(this);
        nameInput.setHint("例如：妈妈");
        nameInput.setSingleLine(true);
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (editing) nameInput.setText(existing.name);
        form.addView(nameInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView dateLabel = Views.text(this, "公历出生日期", 13, getColor(R.color.text_secondary), Typeface.BOLD);
        form.addView(dateLabel, Views.marginParams(this, 0, 14, 0, 3));

        int[] selected = editing
                ? new int[]{existing.birthYear, existing.birthMonth, existing.birthDay}
                : new int[]{1990, 1, 1};
        Button dateButton = new Button(this);
        dateButton.setAllCaps(false);
        updateDateButton(dateButton, selected);
        dateButton.setOnClickListener(view -> showDatePicker(dateButton, selected));
        form.addView(dateButton);

        TextView calLabel = Views.text(this, "提醒历法", 13, getColor(R.color.text_secondary), Typeface.BOLD);
        form.addView(calLabel, Views.marginParams(this, 0, 12, 0, 2));
        LinearLayout calRow = new LinearLayout(this);
        calRow.setOrientation(LinearLayout.HORIZONTAL);
        CheckBox solarCheck = new CheckBox(this);
        solarCheck.setText("公历提醒");
        solarCheck.setChecked(!editing || existing.solarEnabled);
        CheckBox lunarCheck = new CheckBox(this);
        lunarCheck.setText("农历提醒");
        lunarCheck.setChecked(!editing || existing.lunarEnabled);
        calRow.addView(solarCheck);
        LinearLayout.LayoutParams lunarLp = Views.wrapParams(Gravity.CENTER_VERTICAL);
        lunarLp.leftMargin = Views.dp(this, 14);
        calRow.addView(lunarCheck, lunarLp);
        form.addView(calRow);

        TextView noteLabel = Views.text(this, "备注（可选）", 13,
                getColor(R.color.text_secondary), Typeface.BOLD);
        form.addView(noteLabel, Views.marginParams(this, 0, 12, 0, 3));
        EditText noteInput = new EditText(this);
        noteInput.setHint("例如：喜欢的礼物、饮食偏好或其他信息");
        noteInput.setSingleLine(true);
        noteInput.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        noteInput.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(BirthdayPerson.MAX_NOTE_LENGTH)});
        if (editing) noteInput.setText(existing.note);
        form.addView(noteInput, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ScrollView formScroll = new ScrollView(this);
        formScroll.addView(form, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(editing ? "修改生日" : "添加生日")
                .setView(formScroll)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null)
                .create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(view -> {
                    String personName = nameInput.getText().toString().trim();
                    if (personName.isEmpty()) {
                        nameInput.setError("请输入姓名或称呼");
                        return;
                    }
                    if (!solarCheck.isChecked() && !lunarCheck.isChecked()) {
                        Toast.makeText(this, "公历提醒和农历提醒至少保留一项", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (isFutureDate(selected[0], selected[1], selected[2])) {
                        Toast.makeText(this, "出生日期不能晚于今天", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    LunarDate lunarDate = lunarService.solarToLunar(selected[0], selected[1], selected[2]);
                    BirthdayPerson person = new BirthdayPerson(
                            editing ? existing.id : UUID.randomUUID().toString(),
                            personName,
                            selected[0], selected[1], selected[2],
                            lunarDate.month, lunarDate.day, lunarDate.leapMonth,
                            noteInput.getText().toString().trim(),
                            !editing || existing.enabled,
                            solarCheck.isChecked(),
                            lunarCheck.isChecked()
                    );
                    repository.upsert(person);
                    dialog.dismiss();
                    refreshAll();
                    String prefix = (editing ? "已更新，农历" : "已换算为农历")
                            + lunarService.format(lunarDate, false);
                    runInBackground(() -> {
                        long nextAt = scheduler.schedulePerson(person);
                        runOnUiThread(() -> {
                            if (isFinishing() || isDestroyed()) return;
                            String msg = nextAt > 0
                                    ? prefix + "\n下次闹钟：" + formatAlarmTimestamp(nextAt)
                                    : prefix;
                            Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                        });
                    });
                    if (!editing) requestNotificationPermission();
                }));
        dialog.show();
    }

    private void showNoteDialog(BirthdayPerson person) {
        new AlertDialog.Builder(this)
                .setTitle(person.name + "的备注")
                .setMessage(person.note)
                .setNegativeButton("关闭", null)
                .setPositiveButton("修改备注", (dialog, which) -> showNoteEditor(person))
                .show();
    }

    private void showNoteEditor(BirthdayPerson person) {
        BirthdayPerson current = repository.findById(person.id);
        if (current == null) return;

        EditText input = new EditText(this);
        input.setHint("输入备注内容");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(4);
        input.setMaxLines(8);
        input.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setFilters(new InputFilter[]{
                new InputFilter.LengthFilter(BirthdayPerson.MAX_NOTE_LENGTH)});
        input.setBackgroundResource(R.drawable.bg_card);
        input.setText(current.note);
        input.setSelection(input.length());

        LinearLayout inputContainer = new LinearLayout(this);
        inputContainer.setPadding(Views.dp(this, 20), Views.dp(this, 8), Views.dp(this, 20), 0);
        inputContainer.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(current.note.isEmpty() ? "添加备注" : "修改备注")
                .setView(inputContainer)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    BirthdayPerson latest = repository.findById(current.id);
                    if (latest == null) return;
                    repository.upsert(latest.withNote(input.getText().toString().trim()));
                    refreshAll();
                    Toast.makeText(this, "备注已保存", Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showDatePicker(Button dateButton, int[] selected) {
        LinearLayout pickerContent = new LinearLayout(this);
        pickerContent.setOrientation(LinearLayout.VERTICAL);
        pickerContent.setPadding(Views.dp(this, 20), Views.dp(this, 8), Views.dp(this, 20), 0);

        TextView lunarPreview = Views.text(this, "", 16, getColor(R.color.primary), Typeface.BOLD);
        lunarPreview.setGravity(Gravity.CENTER);
        lunarPreview.setLineSpacing(0, 1.18f);
        pickerContent.addView(lunarPreview, Views.marginParams(this, 0, 0, 0, 8));

        DatePicker picker = new DatePicker(this);
        Calendar minimum = Calendar.getInstance();
        minimum.clear();
        minimum.set(1901, Calendar.JANUARY, 1);
        picker.setMinDate(minimum.getTimeInMillis());
        picker.setMaxDate(System.currentTimeMillis());
        picker.init(
                selected[0], selected[1] - 1, selected[2],
                (view, year, zeroBasedMonth, day) -> updateLunarPreview(
                        lunarPreview, year, zeroBasedMonth + 1, day)
        );
        updateLunarPreview(lunarPreview, selected[0], selected[1], selected[2]);
        pickerContent.addView(picker, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("选择公历出生日期")
                .setView(pickerContent)
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", (dialog, which) -> {
                    selected[0] = picker.getYear();
                    selected[1] = picker.getMonth() + 1;
                    selected[2] = picker.getDayOfMonth();
                    updateDateButton(dateButton, selected);
                })
                .show();
    }

    private void updateDateButton(Button button, int[] selected) {
        LunarDate lunar = lunarService.solarToLunar(selected[0], selected[1], selected[2]);
        button.setText(String.format(Locale.CHINA, "公历  %04d 年 %02d 月 %02d 日\n农历  %s",
                selected[0], selected[1], selected[2], lunarService.format(lunar, true)));
    }

    private void updateLunarPreview(TextView preview, int year, int month, int day) {
        LunarDate lunar = lunarService.solarToLunar(year, month, day);
        preview.setText(String.format(Locale.CHINA, "所选：%04d年%02d月%02d日\n农历：%s",
                year, month, day, lunarService.format(lunar, true)));
    }

    private void confirmDelete(BirthdayPerson person) {
        new AlertDialog.Builder(this)
                .setTitle("删除“" + person.name + "”？")
                .setMessage("对应的公历和农历提醒也会一并取消。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    scheduler.cancelPerson(person.id);
                    repository.delete(person.id);
                    refreshAll();
                })
                .show();
    }

    private boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return getSystemService(NotificationManager.class).areNotificationsEnabled();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        } else if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + getPackageName()));
            }
            startActivity(intent);
        }
    }

    private void chooseReminderTime() {
        ReminderTime current = ReminderPreferences.get(this);
        boolean is24Hour = android.text.format.DateFormat.is24HourFormat(this);
        new TimePickerDialog(this, (view, hourOfDay, minute) -> {
            ReminderTime selected = new ReminderTime(hourOfDay, minute);
            ReminderPreferences.set(this, selected);
            refreshAll();
            refreshSettingsDialogIfOpen();
            rescheduleAndNotifyNext("已改为每天 " + selected.format() + " 提醒");
        }, current.hour, current.minute, is24Hour).show();
    }

    private void testReminderIn5Seconds() {
        if (!hasNotificationPermission()) {
            Toast.makeText(this, "请先授予通知权限再测试", Toast.LENGTH_LONG).show();
            requestNotificationPermission();
            return;
        }
        runInBackground(() -> scheduler.scheduleTestReminder(5));
        Toast.makeText(this, "已安排 5 秒后测试提醒，可切后台或锁屏等待", Toast.LENGTH_LONG).show();
    }

    private void rescheduleAndNotifyNext(String prefix) {
        runInBackground(() -> {
            long nextAt = scheduler.rescheduleAll();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                String msg = nextAt > 0
                        ? prefix + "\n最近闹钟：" + formatAlarmTimestamp(nextAt)
                        : prefix;
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
            });
        });
    }

    private String formatAlarmTimestamp(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(new Date(millis));
    }

    private void openAppSettings() {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + getPackageName()));
        try {
            startActivity(intent);
        } catch (Exception error) {
            Toast.makeText(this, "无法打开应用设置", Toast.LENGTH_SHORT).show();
        }
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        try {
            Intent intent = new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM);
            intent.setData(Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        } catch (Exception error) {
            Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            fallback.setData(Uri.parse("package:" + getPackageName()));
            startActivity(fallback);
        }
    }

    private boolean isFutureDate(int year, int month, int day) {
        Calendar chosen = Calendar.getInstance();
        chosen.clear();
        chosen.set(year, month - 1, day, 0, 0, 0);
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 23);
        today.set(Calendar.MINUTE, 59);
        today.set(Calendar.SECOND, 59);
        return chosen.after(today);
    }

    private void runInBackground(Runnable runnable) {
        ReminderScheduler.executeSerial(runnable);
    }
}
