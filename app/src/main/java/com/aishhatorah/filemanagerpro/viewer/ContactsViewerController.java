package com.aishhatorah.filemanagerpro.viewer;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentProviderOperation;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.provider.ContactsContract;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.aishhatorah.filemanagerpro.AppLogger;
import com.aishhatorah.filemanagerpro.FileConflictDialogHelper;
import com.aishhatorah.filemanagerpro.OperationProgressHelper;
import com.aishhatorah.filemanagerpro.PrefsManager;
import com.aishhatorah.filemanagerpro.R;
import com.aishhatorah.filemanagerpro.StorageUtils;
import com.aishhatorah.filemanagerpro.ThemeHelper;
import com.aishhatorah.filemanagerpro.ThemedDialogHelper;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * מציג ועורך מובנה לקובצי גיבוי אנשי קשר (.vcf / .vcard):
 * - טעינה אסינכרונית עם מסך טעינה שקוף וכפתור ביטול
 * - חיפוש מיידי לפי שם, טלפון, מייל, ארגון או הערה
 * - חיוג בלחיצה על מספר, שליחת דוא״ל, העתקה מהירה ללוח
 * - הוספה, עריכה מלאה ומחיקה של אנשי קשר עם שמירה לקובץ (וגיבוי .bak אוטומטי לפי הגדרה)
 * - ייבוא נוח לאפליקציית אנשי הקשר של המכשיר.
 */
public class ContactsViewerController {

    private static final int REQ_READ_CONTACTS_SYNC = 4101;
    private static final int REQ_READ_CONTACTS_BACKUP = 4102;
    private static final int REQ_WRITE_CONTACTS_IMPORT = 4103;

    private final AppCompatActivity activity;
    private final ViewerHost host;

    private final List<VCardCodec.VCardContact> allContacts = new ArrayList<>();
    private final List<VCardCodec.VCardContact> filteredContacts = new ArrayList<>();
    private final ContactsMultiSelectState<VCardCodec.VCardContact> multiSelect = new ContactsMultiSelectState<>();
    private final AtomicBoolean loadCancelled = new AtomicBoolean(false);

    private ContactsAdapter adapter;
    private TextView tvSummary;
    private TextView tvSubSummary;
    private ImageButton btnExitSelect;
    private ImageButton btnAdd;
    private ImageButton btnSave;
    private ImageButton btnMenu;
    private Button btnSelectAll;
    private ImageButton btnDeleteSelected;
    private LinearLayout undoBar;
    private TextView tvUndoMsg;
    private List<VCardCodec.VCardContact> lastDeletedSnapshot = null;
    private int lastDeletedCount = 0;
    private boolean lastDeletedPrevDirty = false;
    private String currentQuery = "";
    private boolean dirty = false;
    private int currentTheme = PrefsManager.THEME_LIGHT;
    private int currentTextPrimary = Color.BLACK;
    private int currentTextSecondary = Color.GRAY;
    private int currentAccent = Color.BLUE;
    private int currentCardColor = Color.WHITE;

    public ContactsViewerController(ViewerHost host) {
        this.host = host;
        this.activity = host.getActivity();
    }

    public boolean hasUnsavedChanges() {
        return dirty;
    }

    public boolean isInMultiSelectMode() {
        return multiSelect.isActive();
    }

    public void exitMultiSelectMode() {
        if (!multiSelect.isActive()) return;
        multiSelect.exit();
        updateHeaderModeAndControls();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    public void destroy() {
        loadCancelled.set(true);
    }

    public void promptSaveOrDiscard(Runnable onProceed) {
        if (!dirty) {
            if (onProceed != null) onProceed.run();
            return;
        }
        ThemedDialogHelper.showCustomDialog(
                activity,
                "שינויים לא נשמרו",
                "בוצעו שינויים ברשימת אנשי הקשר בקובץ. האם לשמור לפני היציאה?",
                null,
                "שמור וצא",
                () -> saveContactsFile(true, onProceed),
                "צא בלי לשמור",
                () -> {
                    dirty = false;
                    if (onProceed != null) onProceed.run();
                },
                false
        );
    }

    public void render(LinearLayout contentArea, int cardColor, int textPrimary, int textSecondary, int accent, int theme) {
        this.currentTheme = theme;
        this.currentTextPrimary = textPrimary;
        this.currentTextSecondary = textSecondary;
        this.currentAccent = accent;
        this.currentCardColor = cardColor;
        loadCancelled.set(false);
        dirty = false;

        contentArea.removeAllViews();
        contentArea.setGravity(Gravity.TOP);

        File targetFile = host.getTargetFile();
        if (targetFile == null || !targetFile.exists()) {
            TextView tvErr = new TextView(activity);
            tvErr.setText("קובץ אנשי הקשר אינו זמין");
            tvErr.setTextColor(textSecondary);
            contentArea.addView(tvErr);
            return;
        }

        FrameLayout stage = new FrameLayout(activity);
        contentArea.addView(stage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout mainCol = new LinearLayout(activity);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        mainCol.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        stage.addView(mainCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        boolean dark = ThemeHelper.isDarkSurface(activity, theme);

        // כרטיס כותרת, פעולות וחיפוש
        LinearLayout topCard = new LinearLayout(activity);
        topCard.setOrientation(LinearLayout.VERTICAL);
        topCard.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        topCard.setPadding(dp(12), dp(10), dp(12), dp(10));
        topCard.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 16f, false, false));

        LinearLayout actionRow = new LinearLayout(activity);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);

        btnExitSelect = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_close, textPrimary, activity.getString(R.string.btn_cancel), 48, 12,
                v -> exitMultiSelectMode());
        btnExitSelect.setVisibility(View.GONE);
        actionRow.addView(btnExitSelect);

        LinearLayout titleCol = new LinearLayout(activity);
        titleCol.setOrientation(LinearLayout.VERTICAL);

        tvSummary = new TextView(activity);
        tvSummary.setText("טוען אנשי קשר...");
        tvSummary.setTextColor(textPrimary);
        tvSummary.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        tvSummary.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvSummary);
        titleCol.addView(tvSummary);

        tvSubSummary = new TextView(activity);
        tvSubSummary.setTextColor(textSecondary);
        tvSubSummary.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
        ThemeHelper.applySmartRtlText(tvSubSummary);
        tvSubSummary.setVisibility(View.GONE);
        titleCol.addView(tvSubSummary);

        actionRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        btnAdd = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_add, accent, "איש קשר חדש", 48, 13,
                v -> showEditContactDialog(null, -1));
        actionRow.addView(btnAdd);

        btnSave = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_check, textSecondary, "שמור שינויים", 48, 13,
                v -> saveContactsFile(false, null));
        btnSave.setAlpha(0.5f);
        actionRow.addView(btnSave);

        btnMenu = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_menu, textPrimary, activity.getString(R.string.contacts_menu_cd), 48, 13,
                this::showDeviceContactsMenu);
        actionRow.addView(btnMenu);

        btnSelectAll = createSmallPillActionButton(activity.getString(R.string.contacts_select_all));
        btnSelectAll.setMinHeight(dp(40));
        btnSelectAll.setMinimumHeight(dp(40));
        btnSelectAll.setVisibility(View.GONE);
        btnSelectAll.setOnClickListener(v -> {
            multiSelect.toggleSelectAllDisplayed(filteredContacts);
            updateHeaderModeAndControls();
            if (adapter != null) adapter.notifyDataSetChanged();
        });
        LinearLayout.LayoutParams selAllLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        selAllLp.setMarginEnd(dp(4));
        actionRow.addView(btnSelectAll, selAllLp);

        int dangerColor = dark ? Color.parseColor("#F87171") : Color.parseColor("#DC2626");
        btnDeleteSelected = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_delete, dangerColor, activity.getString(R.string.contacts_delete_selected_cd), 48, 13,
                v -> confirmDeleteSelectedContacts());
        btnDeleteSelected.setVisibility(View.GONE);
        actionRow.addView(btnDeleteSelected);

        topCard.addView(actionRow);

        // שורת חיפוש ממוקדת בקובץ
        LinearLayout searchRow = new LinearLayout(activity);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(dp(10), dp(4), dp(8), dp(4));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setCornerRadius(dp(12));
        searchBg.setColor(ColorUtils.setAlphaComponent(cardColor, dark ? 150 : 210));
        searchBg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(accent, 90));
        searchRow.setBackground(searchBg);

        ImageView ivSearch = new ImageView(activity);
        ivSearch.setImageResource(R.drawable.ic_search);
        ivSearch.setColorFilter(textSecondary);
        LinearLayout.LayoutParams sIcLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        sIcLp.setMarginEnd(dp(8));
        searchRow.addView(ivSearch, sIcLp);

        EditText etSearch = new EditText(activity);
        etSearch.setBackground(null);
        etSearch.setHint("חפש לפי שם, טלפון, מייל או הערה...");
        etSearch.setHintTextColor(textSecondary);
        etSearch.setTextColor(textPrimary);
        etSearch.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        etSearch.setSingleLine(true);
        etSearch.setTextDirection(View.TEXT_DIRECTION_RTL);
        etSearch.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        searchRow.addView(etSearch, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageButton btnClearSearch = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_close, textSecondary, "נקה חיפוש", 40, 10,
                v -> etSearch.setText(""));
        btnClearSearch.setVisibility(View.GONE);
        searchRow.addView(btnClearSearch);

        LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        srLp.topMargin = dp(8);
        topCard.addView(searchRow, srLp);

        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.bottomMargin = dp(8);
        mainCol.addView(topCard, tcLp);

        // סרגל ביטול מחיקה מהיר לפני שמירה לקובץ
        undoBar = new LinearLayout(activity);
        undoBar.setOrientation(LinearLayout.HORIZONTAL);
        undoBar.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        undoBar.setGravity(Gravity.CENTER_VERTICAL);
        undoBar.setPadding(dp(12), dp(8), dp(12), dp(8));
        undoBar.setBackground(ThemeHelper.createGlassCardBackground(activity, theme, 14f, true, true));
        undoBar.setVisibility(View.GONE);

        tvUndoMsg = new TextView(activity);
        tvUndoMsg.setTextColor(textPrimary);
        tvUndoMsg.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvUndoMsg.setTypeface(Typeface.DEFAULT_BOLD);
        ThemeHelper.applySmartRtlText(tvUndoMsg);
        undoBar.addView(tvUndoMsg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button btnUndoDelete = createSmallPillActionButton(activity.getString(R.string.contacts_undo_delete));
        btnUndoDelete.setOnClickListener(v -> undoLastBatchDelete());
        undoBar.addView(btnUndoDelete);

        LinearLayout.LayoutParams undoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        undoLp.bottomMargin = dp(8);
        mainCol.addView(undoBar, undoLp);

        RecyclerView rv = new RecyclerView(activity);
        rv.setLayoutManager(new LinearLayoutManager(activity));
        rv.setClipToPadding(false);
        rv.setPadding(0, 0, 0, dp(12));
        adapter = new ContactsAdapter();
        rv.setAdapter(adapter);
        mainCol.addView(rv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                currentQuery = s != null ? s.toString().trim() : "";
                btnClearSearch.setVisibility(currentQuery.isEmpty() ? View.GONE : View.VISIBLE);
                applyFilterAndRefresh();
            }
        });

        final FrameLayout loadingOverlay = ViewerUiHelper.createDocumentLoadingOverlay(
                activity, theme, accent, textPrimary, () -> {
                    loadCancelled.set(true);
                    activity.finish();
                });
        stage.addView(loadingOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        host.getExecutor().execute(() -> {
            List<VCardCodec.VCardContact> parsed = new ArrayList<>();
            String error = null;
            try {
                String text = readVCardText(targetFile);
                if (!loadCancelled.get()) {
                    parsed = VCardCodec.parse(text);
                }
            } catch (Throwable t) {
                error = t.getMessage();
                AppLogger.error(activity, "ContactsViewer", "Failed reading VCF: " + targetFile.getName(), t);
            }
            final List<VCardCodec.VCardContact> finalParsed = parsed;
            final String finalError = error;
            host.getUiHandler().post(() -> {
                if (loadCancelled.get() || activity.isFinishing() || activity.isDestroyed()) return;
                loadingOverlay.setVisibility(View.GONE);
                stage.removeView(loadingOverlay);
                allContacts.clear();
                allContacts.addAll(finalParsed);
                applyFilterAndRefresh();
                if (finalError != null) {
                    Toast.makeText(activity, "שגיאה בקריאת הקובץ: " + finalError, Toast.LENGTH_LONG).show();
                } else if (allContacts.isEmpty()) {
                    Toast.makeText(activity, "לא נמצאו אנשי קשר בקובץ — ניתן להוסיף ידנית באמצעות הכפתור +", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private String readVCardText(File file) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (FileInputStream fis = new FileInputStream(file)) {
            int r;
            byte[] chunk = new byte[16384];
            while ((r = fis.read(chunk)) != -1) {
                if (loadCancelled.get()) break;
                bos.write(chunk, 0, r);
            }
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private void applyFilterAndRefresh() {
        filteredContacts.clear();
        String q = currentQuery.toLowerCase(Locale.ROOT);
        for (VCardCodec.VCardContact c : allContacts) {
            if (q.isEmpty() || matchesQuery(c, q)) {
                filteredContacts.add(c);
            }
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
        updateSummaryHeader();
    }

    private static boolean matchesQuery(VCardCodec.VCardContact c, String q) {
        if (c.getDisplayName().toLowerCase(Locale.ROOT).contains(q)) return true;
        if (c.organization.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (c.jobTitle.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (c.address.toLowerCase(Locale.ROOT).contains(q)) return true;
        if (c.note.toLowerCase(Locale.ROOT).contains(q)) return true;
        for (VCardCodec.LabeledValue p : c.phones) {
            if (p.value.toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        for (VCardCodec.LabeledValue e : c.emails) {
            if (e.value.toLowerCase(Locale.ROOT).contains(q)) return true;
        }
        return false;
    }

    private void updateSummaryHeader() {
        updateHeaderModeAndControls();
    }

    private void updateHeaderModeAndControls() {
        boolean selecting = multiSelect.isActive();
        if (btnExitSelect != null) btnExitSelect.setVisibility(selecting ? View.VISIBLE : View.GONE);
        if (btnSelectAll != null) {
            btnSelectAll.setVisibility(selecting ? View.VISIBLE : View.GONE);
            if (selecting) {
                boolean allShownSelected = multiSelect.areAllDisplayedSelected(filteredContacts);
                btnSelectAll.setText(allShownSelected
                        ? activity.getString(R.string.contacts_deselect_all)
                        : activity.getString(R.string.contacts_select_all));
                btnSelectAll.setEnabled(!filteredContacts.isEmpty());
                btnSelectAll.setAlpha(filteredContacts.isEmpty() ? 0.45f : 1f);
            }
        }
        if (btnDeleteSelected != null) {
            btnDeleteSelected.setVisibility(selecting ? View.VISIBLE : View.GONE);
            boolean hasSelection = multiSelect.getSelectedCount() > 0;
            btnDeleteSelected.setEnabled(hasSelection);
            btnDeleteSelected.setAlpha(hasSelection ? 1f : 0.35f);
        }
        if (btnAdd != null) btnAdd.setVisibility(selecting ? View.GONE : View.VISIBLE);
        if (btnSave != null) {
            btnSave.setVisibility(selecting ? View.GONE : View.VISIBLE);
            btnSave.setColorFilter(dirty ? currentAccent : currentTextSecondary);
            btnSave.setAlpha(dirty ? 1f : 0.48f);
        }
        if (btnMenu != null) btnMenu.setVisibility(selecting ? View.GONE : View.VISIBLE);

        if (tvSummary != null) {
            if (selecting) {
                tvSummary.setText(activity.getString(R.string.contacts_multi_select_title));
            } else {
                String base;
                if (currentQuery.isEmpty()) {
                    base = allContacts.size() + " אנשי קשר בקובץ";
                } else {
                    base = "נמצאו " + filteredContacts.size() + " מתוך " + allContacts.size() + " אנשי קשר";
                }
                if (dirty) {
                    base += " • קיימים שינויים לשמירה";
                }
                tvSummary.setText(ThemeHelper.formatBidiRtlText(base));
            }
        }
        if (tvSubSummary != null) {
            if (selecting) {
                tvSubSummary.setVisibility(View.VISIBLE);
                int selTotal = multiSelect.getSelectedCount();
                String subText = currentQuery.isEmpty()
                        ? activity.getString(R.string.contacts_selected_count, selTotal)
                        : activity.getString(R.string.contacts_selected_displayed_count, selTotal, filteredContacts.size());
                tvSubSummary.setText(ThemeHelper.formatBidiRtlText(subText));
            } else {
                tvSubSummary.setVisibility(View.GONE);
            }
        }
        if (undoBar != null) {
            boolean showUndo = !selecting && lastDeletedSnapshot != null && lastDeletedCount > 0;
            undoBar.setVisibility(showUndo ? View.VISIBLE : View.GONE);
            if (showUndo && tvUndoMsg != null) {
                tvUndoMsg.setText(ThemeHelper.formatBidiRtlText(
                        activity.getString(R.string.contacts_deleted_banner, lastDeletedCount)));
            }
        }
    }

    private void saveContactsFile(boolean closeAfter, Runnable afterSave) {
        File target = host.getTargetFile();
        if (target == null) return;
        String serialized = VCardCodec.serialize(allContacts);
        host.getExecutor().execute(() -> {
            boolean saved = false;
            String errMsg = null;
            try {
                if (PrefsManager.isCreateBackupOnSave(activity) && target.exists() && target.length() > 0) {
                    File bak = new File(target.getParentFile(), target.getName() + ".bak");
                    try (FileInputStream fis = new FileInputStream(target);
                         FileOutputStream fos = new FileOutputStream(bak)) {
                        byte[] buf = new byte[8192];
                        int r;
                        while ((r = fis.read(buf)) != -1) {
                            fos.write(buf, 0, r);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                File tmp = new File(target.getParentFile(), "." + target.getName() + ".tmp");
                try (FileOutputStream fos = new FileOutputStream(tmp)) {
                    fos.write(serialized.getBytes(StandardCharsets.UTF_8));
                    fos.getFD().sync();
                }
                if (tmp.renameTo(target)) {
                    saved = true;
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    try (FileOutputStream fos = new FileOutputStream(target, false)) {
                        fos.write(serialized.getBytes(StandardCharsets.UTF_8));
                    }
                    saved = true;
                }
            } catch (Throwable t) {
                errMsg = t.getMessage();
                AppLogger.error(activity, "ContactsViewer", "Failed saving VCF", t);
            }
            final boolean finalSaved = saved;
            final String finalErr = errMsg;
            host.getUiHandler().post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                if (finalSaved) {
                    dirty = false;
                    lastDeletedSnapshot = null;
                    lastDeletedCount = 0;
                    updateSummaryHeader();
                    Toast.makeText(activity, "קובץ אנשי הקשר נשמר בהצלחה", Toast.LENGTH_SHORT).show();
                    if (closeAfter && afterSave != null) {
                        afterSave.run();
                    }
                } else {
                    Toast.makeText(activity, "השמירה נכשלה: " + (finalErr != null ? finalErr : "אין הרשאת כתיבה"), Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void showDeviceContactsMenu(View anchor) {
        List<String> opts = Arrays.asList(
                activity.getString(R.string.contacts_multi_select_menu),
                activity.getString(R.string.contacts_import_device),
                "ייבוא באמצעות אפליקציית אנשי הקשר",
                activity.getString(R.string.contacts_sync_device),
                activity.getString(R.string.contacts_backup_new)
        );
        ThemedDialogHelper.showThemedMenu(
                activity,
                anchor,
                "פעולות אנשי קשר",
                "בחירה מרובה, שמירה או משיכה מאנשי הקשר במכשיר:",
                opts,
                which -> {
                    if (which == 0) {
                        enterMultiSelectMode(null);
                    } else if (which == 1) {
                        requestAndRunWriteContactsImport();
                    } else if (which == 2) {
                        importToDeviceContacts();
                    } else if (which == 3) {
                        requestAndRunReadContactsSync();
                    } else if (which == 4) {
                        requestAndRunBackupDeviceContacts();
                    }
                }
        );
    }

    private void enterMultiSelectMode(VCardCodec.VCardContact initialContact) {
        if (allContacts.isEmpty()) {
            Toast.makeText(activity, "אין אנשי קשר לבחירה", Toast.LENGTH_SHORT).show();
            return;
        }
        if (tvSummary != null) {
            tvSummary.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
        multiSelect.enter(initialContact);
        updateHeaderModeAndControls();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void confirmDeleteSelectedContacts() {
        int count = multiSelect.getSelectedCount();
        if (count <= 0) return;
        ThemedDialogHelper.showCustomDialog(
                activity,
                activity.getString(R.string.contacts_delete_confirm_title, count),
                activity.getString(R.string.contacts_delete_confirm_msg),
                null,
                "מחק (" + count + ")",
                () -> {
                    lastDeletedSnapshot = new ArrayList<>(allContacts);
                    lastDeletedPrevDirty = dirty;
                    int removed = multiSelect.deleteSelectedFrom(allContacts);
                    lastDeletedCount = removed;
                    if (removed > 0) {
                        dirty = true;
                    }
                    applyFilterAndRefresh();
                },
                activity.getString(R.string.btn_cancel),
                null,
                true
        );
    }

    private void undoLastBatchDelete() {
        if (lastDeletedSnapshot == null) return;
        allContacts.clear();
        allContacts.addAll(lastDeletedSnapshot);
        dirty = lastDeletedPrevDirty;
        lastDeletedSnapshot = null;
        lastDeletedCount = 0;
        applyFilterAndRefresh();
    }

    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        boolean granted = grantResults != null && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (requestCode == REQ_READ_CONTACTS_SYNC) {
            if (granted) {
                syncFromDeviceContacts();
            } else {
                Toast.makeText(activity, activity.getString(R.string.contacts_perm_read_denied), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_READ_CONTACTS_BACKUP) {
            if (granted) {
                backupDeviceContactsToNewFile();
            } else {
                Toast.makeText(activity, activity.getString(R.string.contacts_perm_read_denied), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_WRITE_CONTACTS_IMPORT) {
            if (granted) {
                directImportAllContactsToDevice();
            } else {
                Toast.makeText(activity, activity.getString(R.string.contacts_perm_write_denied), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void requestAndRunReadContactsSync() {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            syncFromDeviceContacts();
        } else {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.READ_CONTACTS}, REQ_READ_CONTACTS_SYNC);
        }
    }

    private void requestAndRunBackupDeviceContacts() {
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            backupDeviceContactsToNewFile();
        } else {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.READ_CONTACTS}, REQ_READ_CONTACTS_BACKUP);
        }
    }

    private void requestAndRunWriteContactsImport() {
        if (allContacts.isEmpty()) {
            Toast.makeText(activity, "אין אנשי קשר בקובץ לייבוא", Toast.LENGTH_SHORT).show();
            return;
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            directImportAllContactsToDevice();
        } else {
            ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.WRITE_CONTACTS}, REQ_WRITE_CONTACTS_IMPORT);
        }
    }

    private void syncFromDeviceContacts() {
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                activity, "סנכרון מאנשי הקשר במכשיר", "קורא אנשי קשר...", true);
        host.getExecutor().execute(() -> {
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                List<VCardCodec.VCardContact> deviceList = readDeviceContacts(progress);
                OperationProgressHelper.throwIfCancelled();
                Set<String> existingKeys = new HashSet<>();
                for (VCardCodec.VCardContact c : allContacts) {
                    existingKeys.add(contactDedupeKey(c));
                }
                List<VCardCodec.VCardContact> added = new ArrayList<>();
                for (VCardCodec.VCardContact dc : deviceList) {
                    String k = contactDedupeKey(dc);
                    if (!existingKeys.contains(k)) {
                        existingKeys.add(k);
                        added.add(dc);
                    }
                }
                host.getUiHandler().post(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (!added.isEmpty()) {
                        allContacts.addAll(added);
                        dirty = true;
                        applyFilterAndRefresh();
                    }
                    Toast.makeText(activity,
                            added.isEmpty()
                                    ? "כל אנשי הקשר במכשיר כבר קיימים בקובץ (" + deviceList.size() + " נסרקו)"
                                    : ("סונכרנו " + added.size() + " אנשי קשר חדשים מהמכשיר — לחץ על V לשמירה"),
                            Toast.LENGTH_LONG).show();
                });
            } catch (Throwable t) {
                boolean cancelled = OperationProgressHelper.isCancellationException(t);
                if (!cancelled) AppLogger.error(activity, "ContactsViewer", "Device sync failed", t);
                host.getUiHandler().post(() -> Toast.makeText(activity,
                        cancelled ? "הסנכרון בוטל" : ("שגיאה בסנכרון: " + t.getMessage()),
                        Toast.LENGTH_LONG).show());
            } finally {
                progress.finish();
            }
        });
    }

    private void backupDeviceContactsToNewFile() {
        File target = host.getTargetFile();
        File parentDir = (target != null && target.getParentFile() != null)
                ? target.getParentFile()
                : activity.getFilesDir();
        String dateStamp = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US).format(LocalDate.now());
        File candidate = new File(parentDir, "contacts_backup_" + dateStamp + ".vcf");

        Runnable proceed = () -> writeDeviceBackupFile(candidate);
        if (candidate.exists()) {
            FileConflictDialogHelper.showAsync(activity, candidate, false, false, decision -> {
                FileConflictDialogHelper.Resolution res = decision.resolution;
                if (res == FileConflictDialogHelper.Resolution.CANCEL
                        || res == FileConflictDialogHelper.Resolution.SKIP) {
                    return;
                }
                if (res == FileConflictDialogHelper.Resolution.RENAME) {
                    writeDeviceBackupFile(StorageUtils.uniqueDestinationFile(parentDir, candidate.getName()));
                } else {
                    writeDeviceBackupFile(candidate);
                }
            });
        } else {
            proceed.run();
        }
    }

    private void writeDeviceBackupFile(File outFile) {
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                activity, "גיבוי אנשי קשר לקובץ חדש", outFile.getName(), true);
        host.getExecutor().execute(() -> {
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                List<VCardCodec.VCardContact> deviceList = readDeviceContacts(progress);
                OperationProgressHelper.throwIfCancelled();
                if (deviceList.isEmpty()) {
                    host.getUiHandler().post(() -> Toast.makeText(activity, "לא נמצאו אנשי קשר במכשיר לגיבוי", Toast.LENGTH_SHORT).show());
                    return;
                }
                String payload = VCardCodec.serialize(deviceList);
                try (FileOutputStream fos = new FileOutputStream(outFile, false)) {
                    fos.write(payload.getBytes(StandardCharsets.UTF_8));
                    fos.getFD().sync();
                }
                host.getUiHandler().post(() -> Toast.makeText(activity,
                        "גובו " + deviceList.size() + " אנשי קשר אל " + outFile.getName(),
                        Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                if (outFile.exists()) outFile.delete();
                boolean cancelled = OperationProgressHelper.isCancellationException(t);
                if (!cancelled) AppLogger.error(activity, "ContactsViewer", "Device backup failed", t);
                host.getUiHandler().post(() -> Toast.makeText(activity,
                        cancelled ? "הגיבוי בוטל" : ("שגיאה בגיבוי: " + t.getMessage()),
                        Toast.LENGTH_LONG).show());
            } finally {
                progress.finish();
            }
        });
    }

    private void directImportAllContactsToDevice() {
        final List<VCardCodec.VCardContact> snapshot = new ArrayList<>(allContacts);
        final OperationProgressHelper.Handle progress = OperationProgressHelper.show(
                activity, "שמירה ישירה לאנשי הקשר במכשיר", snapshot.size() + " אנשי קשר", true);
        host.getExecutor().execute(() -> {
            int imported = 0;
            try (OperationProgressHelper.ThreadScope ignored = progress.bindWorkerThread()) {
                ContentResolver cr = activity.getContentResolver();
                int total = snapshot.size();
                for (int i = 0; i < total; i++) {
                    OperationProgressHelper.throwIfCancelled();
                    VCardCodec.VCardContact c = snapshot.get(i);
                    ArrayList<ContentProviderOperation> ops = new ArrayList<>();
                    ops.add(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                            .build());
                    String disp = c.getDisplayName();
                    if (!disp.isEmpty()) {
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, disp)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, c.givenName)
                                .withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, c.familyName)
                                .build());
                    }
                    for (VCardCodec.LabeledValue ph : c.phones) {
                        if (ph.value == null || ph.value.trim().isEmpty()) continue;
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, ph.value.trim())
                                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, mapHebrewPhoneLabelToAndroidType(ph.label))
                                .build());
                    }
                    for (VCardCodec.LabeledValue em : c.emails) {
                        if (em.value == null || em.value.trim().isEmpty()) continue;
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, em.value.trim())
                                .withValue(ContactsContract.CommonDataKinds.Email.TYPE, ContactsContract.CommonDataKinds.Email.TYPE_HOME)
                                .build());
                    }
                    if (!c.organization.isEmpty() || !c.jobTitle.isEmpty()) {
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, c.organization)
                                .withValue(ContactsContract.CommonDataKinds.Organization.TITLE, c.jobTitle)
                                .build());
                    }
                    if (!c.note.isEmpty()) {
                        ops.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                                .withValue(ContactsContract.CommonDataKinds.Note.NOTE, c.note)
                                .build());
                    }
                    cr.applyBatch(ContactsContract.AUTHORITY, ops);
                    imported++;
                    progress.updateCounts(disp, imported, total, "מייבא למכשיר...");
                }
                final int finalImported = imported;
                host.getUiHandler().post(() -> Toast.makeText(activity,
                        "נשמרו " + finalImported + " אנשי קשר במכשיר בהצלחה",
                        Toast.LENGTH_LONG).show());
            } catch (Throwable t) {
                boolean cancelled = OperationProgressHelper.isCancellationException(t);
                if (!cancelled) AppLogger.error(activity, "ContactsViewer", "Direct import failed", t);
                final int finalImported = imported;
                host.getUiHandler().post(() -> Toast.makeText(activity,
                        cancelled ? ("הייבוא בוטל (" + finalImported + " נוספו)") : ("שגיאה בייבוא ישיר: " + t.getMessage()),
                        Toast.LENGTH_LONG).show());
            } finally {
                progress.finish();
            }
        });
    }

    private List<VCardCodec.VCardContact> readDeviceContacts(OperationProgressHelper.Handle progress) throws java.io.IOException {
        Map<Long, VCardCodec.VCardContact> byId = new LinkedHashMap<>();
        ContentResolver cr = activity.getContentResolver();
        String[] dataProj = new String[]{
                ContactsContract.Data.CONTACT_ID,
                ContactsContract.Data.DISPLAY_NAME_PRIMARY,
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.DATA1,
                ContactsContract.Data.DATA2,
                ContactsContract.Data.DATA3,
                ContactsContract.Data.DATA4
        };
        int rowCount = 0;
        try (Cursor c = cr.query(ContactsContract.Data.CONTENT_URI, dataProj, null, null,
                ContactsContract.Data.DISPLAY_NAME_PRIMARY + " ASC")) {
            if (c != null) {
                int idxId = c.getColumnIndex(ContactsContract.Data.CONTACT_ID);
                int idxDisp = c.getColumnIndex(ContactsContract.Data.DISPLAY_NAME_PRIMARY);
                int idxMime = c.getColumnIndex(ContactsContract.Data.MIMETYPE);
                int idxD1 = c.getColumnIndex(ContactsContract.Data.DATA1);
                int idxD2 = c.getColumnIndex(ContactsContract.Data.DATA2);
                int idxD3 = c.getColumnIndex(ContactsContract.Data.DATA3);
                int idxD4 = c.getColumnIndex(ContactsContract.Data.DATA4);
                while (c.moveToNext()) {
                    if ((++rowCount & 31) == 0) {
                        OperationProgressHelper.throwIfCancelled();
                        if (progress != null) {
                            progress.updateIndeterminate("נמצאו " + byId.size() + " אנשי קשר", "סורק מכשיר...");
                        }
                    }
                    long cid = idxId >= 0 ? c.getLong(idxId) : 0L;
                    if (cid <= 0L) continue;
                    VCardCodec.VCardContact entry = byId.get(cid);
                    if (entry == null) {
                        entry = new VCardCodec.VCardContact();
                        String disp = idxDisp >= 0 ? safeStr(c.getString(idxDisp)) : "";
                        entry.fullName = disp;
                        byId.put(cid, entry);
                    }
                    String mime = idxMime >= 0 ? safeStr(c.getString(idxMime)) : "";
                    String d1 = idxD1 >= 0 ? safeStr(c.getString(idxD1)) : "";
                    String d2 = idxD2 >= 0 ? safeStr(c.getString(idxD2)) : "";
                    String d3 = idxD3 >= 0 ? safeStr(c.getString(idxD3)) : "";
                    String d4 = idxD4 >= 0 ? safeStr(c.getString(idxD4)) : "";

                    if (ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty()) entry.fullName = d1;
                        if (!d2.isEmpty()) entry.givenName = d2;
                        if (!d3.isEmpty()) entry.familyName = d3;
                    } else if (ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty()) {
                            int pType = parseIntSafe(d2, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE);
                            String label = mapAndroidPhoneTypeToHebrew(pType);
                            entry.phones.add(new VCardCodec.LabeledValue(label, d1, VCardCodec.hebrewLabelToPhoneType(label)));
                        }
                    } else if (ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty()) {
                            entry.emails.add(new VCardCodec.LabeledValue("אישי", d1, "HOME"));
                        }
                    } else if (ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty()) entry.organization = d1;
                        if (!d4.isEmpty()) entry.jobTitle = d4;
                    } else if (ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty() && entry.address.isEmpty()) entry.address = d1;
                    } else if (ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE.equals(mime)) {
                        if (!d1.isEmpty() && entry.note.isEmpty()) entry.note = d1;
                    }
                }
            }
        }
        List<VCardCodec.VCardContact> out = new ArrayList<>();
        for (VCardCodec.VCardContact item : byId.values()) {
            if (!item.fullName.isEmpty() || !item.phones.isEmpty() || !item.emails.isEmpty()) {
                out.add(item);
            }
        }
        return out;
    }

    private static String safeStr(String s) {
        return s == null ? "" : s.trim();
    }

    private static int parseIntSafe(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable ignored) {
            return def;
        }
    }

    private static String contactDedupeKey(VCardCodec.VCardContact c) {
        String name = c.getDisplayName().trim().toLowerCase(Locale.ROOT);
        String phone = "";
        if (!c.phones.isEmpty() && c.phones.get(0).value != null) {
            phone = c.phones.get(0).value.replaceAll("[^0-9+]", "");
        }
        return name + "|" + phone;
    }

    private static String mapAndroidPhoneTypeToHebrew(int type) {
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_HOME) return "בית";
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_WORK) return "עבודה";
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_FAX_HOME
                || type == ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK) return "פקס";
        if (type == ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE) return "נייד";
        return "אחר";
    }

    private static int mapHebrewPhoneLabelToAndroidType(String lbl) {
        if ("בית".equals(lbl)) return ContactsContract.CommonDataKinds.Phone.TYPE_HOME;
        if ("עבודה".equals(lbl)) return ContactsContract.CommonDataKinds.Phone.TYPE_WORK;
        if ("פקס".equals(lbl)) return ContactsContract.CommonDataKinds.Phone.TYPE_FAX_WORK;
        if ("נייד".equals(lbl)) return ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE;
        return ContactsContract.CommonDataKinds.Phone.TYPE_OTHER;
    }

    private void importToDeviceContacts() {
        File target = host.getTargetFile();
        if (target == null) return;
        try {
            File fileToShare = target;
            if (dirty || !target.exists()) {
                File tmpDir = new File(activity.getCacheDir(), "vcf_import");
                //noinspection ResultOfMethodCallIgnored
                tmpDir.mkdirs();
                File tmpVcf = new File(tmpDir, target.getName());
                try (FileOutputStream fos = new FileOutputStream(tmpVcf)) {
                    fos.write(VCardCodec.serialize(allContacts).getBytes(StandardCharsets.UTF_8));
                }
                fileToShare = tmpVcf;
            }
            Uri uri = com.aishhatorah.filemanagerpro.ShareUriHelper.getUriForAllowedFile(activity, fileToShare);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "text/vcard");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(Intent.createChooser(intent, "ייבוא אנשי קשר למכשיר"));
        } catch (Throwable t) {
            AppLogger.error(activity, "ContactsViewer", "Failed importing VCF", t);
            Toast.makeText(activity, "לא נמצאה אפליקציית אנשי קשר לייבוא", Toast.LENGTH_SHORT).show();
        }
    }

    private void showEditContactDialog(VCardCodec.VCardContact existing, int indexInAll) {
        final boolean isNew = existing == null;
        final VCardCodec.VCardContact draft = new VCardCodec.VCardContact();
        if (existing != null) {
            draft.version = existing.version;
            draft.fullName = existing.fullName;
            draft.givenName = existing.givenName;
            draft.middleName = existing.middleName;
            draft.familyName = existing.familyName;
            draft.organization = existing.organization;
            draft.jobTitle = existing.jobTitle;
            draft.address = existing.address;
            draft.note = existing.note;
            draft.hasPhoto = existing.hasPhoto;
            for (VCardCodec.LabeledValue p : existing.phones) {
                draft.phones.add(new VCardCodec.LabeledValue(p.label, p.value, p.rawTypeParam));
            }
            for (VCardCodec.LabeledValue e : existing.emails) {
                draft.emails.add(new VCardCodec.LabeledValue(e.label, e.value, e.rawTypeParam));
            }
            draft.preservedExtraLines.addAll(existing.preservedExtraLines);
        } else {
            draft.phones.add(new VCardCodec.LabeledValue("נייד", "", "CELL"));
        }

        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        scroll.addView(form);

        EditText etGiven = addLabeledInput(form, "שם פרטי", draft.givenName, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        EditText etFamily = addLabeledInput(form, "שם משפחה", draft.familyName, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);
        EditText etFull = addLabeledInput(form, "שם תצוגה מלא (אופציונלי)", draft.fullName, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME);

        // רשימת טלפונים דינאמית
        LinearLayout phonesHeader = new LinearLayout(activity);
        phonesHeader.setOrientation(LinearLayout.HORIZONTAL);
        phonesHeader.setGravity(Gravity.CENTER_VERTICAL);
        phonesHeader.setPadding(0, dp(8), 0, dp(4));
        TextView tvPhLbl = new TextView(activity);
        tvPhLbl.setText("מספרי טלפון");
        tvPhLbl.setTextColor(currentAccent);
        tvPhLbl.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvPhLbl.setTypeface(Typeface.DEFAULT_BOLD);
        phonesHeader.addView(tvPhLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final LinearLayout phonesBox = new LinearLayout(activity);
        phonesBox.setOrientation(LinearLayout.VERTICAL);
        final List<PhoneRowRef> phoneRows = new ArrayList<>();

        Button btnAddPhone = createSmallPillActionButton("+ הוסף מספר");
        btnAddPhone.setOnClickListener(v -> addPhoneEditorRow(phonesBox, phoneRows, "נייד", "", "CELL"));
        phonesHeader.addView(btnAddPhone);
        form.addView(phonesHeader);
        form.addView(phonesBox);

        if (draft.phones.isEmpty()) {
            addPhoneEditorRow(phonesBox, phoneRows, "נייד", "", "CELL");
        } else {
            for (VCardCodec.LabeledValue p : draft.phones) {
                addPhoneEditorRow(phonesBox, phoneRows, p.label.isEmpty() ? "נייד" : p.label, p.value, p.rawTypeParam);
            }
        }

        // רשימת אימיילים דינאמית
        LinearLayout emailsHeader = new LinearLayout(activity);
        emailsHeader.setOrientation(LinearLayout.HORIZONTAL);
        emailsHeader.setGravity(Gravity.CENTER_VERTICAL);
        emailsHeader.setPadding(0, dp(8), 0, dp(4));
        TextView tvEmLbl = new TextView(activity);
        tvEmLbl.setText("כתובות דוא״ל");
        tvEmLbl.setTextColor(currentAccent);
        tvEmLbl.setTextSize(ThemeHelper.spScaled(activity, 12.5f));
        tvEmLbl.setTypeface(Typeface.DEFAULT_BOLD);
        emailsHeader.addView(tvEmLbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final LinearLayout emailsBox = new LinearLayout(activity);
        emailsBox.setOrientation(LinearLayout.VERTICAL);
        final List<EditText> emailRows = new ArrayList<>();

        Button btnAddEmail = createSmallPillActionButton("+ הוסף מייל");
        btnAddEmail.setOnClickListener(v -> addEmailEditorRow(emailsBox, emailRows, ""));
        emailsHeader.addView(btnAddEmail);
        form.addView(emailsHeader);
        form.addView(emailsBox);

        for (VCardCodec.LabeledValue e : draft.emails) {
            addEmailEditorRow(emailsBox, emailRows, e.value);
        }

        EditText etOrg = addLabeledInput(form, "חברה / ארגון", draft.organization, InputType.TYPE_CLASS_TEXT);
        EditText etTitle = addLabeledInput(form, "תפקיד", draft.jobTitle, InputType.TYPE_CLASS_TEXT);
        EditText etAddr = addLabeledInput(form, "כתובת", draft.address, InputType.TYPE_CLASS_TEXT);
        EditText etNote = addLabeledInput(form, "הערה", draft.note, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);

        ThemedDialogHelper.showCustomDialog(
                activity,
                isNew ? "איש קשר חדש" : "עריכת איש קשר",
                null,
                scroll,
                "אישור",
                () -> {
                    draft.givenName = etGiven.getText().toString().trim();
                    draft.familyName = etFamily.getText().toString().trim();
                    String fn = etFull.getText().toString().trim();
                    if (fn.isEmpty()) {
                        fn = (draft.givenName + " " + draft.familyName).trim();
                    }
                    draft.fullName = fn;
                    draft.organization = etOrg.getText().toString().trim();
                    draft.jobTitle = etTitle.getText().toString().trim();
                    draft.address = etAddr.getText().toString().trim();
                    draft.note = etNote.getText().toString().trim();

                    draft.phones.clear();
                    for (PhoneRowRef pr : phoneRows) {
                        String val = pr.et.getText().toString().trim();
                        if (!val.isEmpty()) {
                            String lbl = pr.typeBtn.getText().toString().trim();
                            draft.phones.add(new VCardCodec.LabeledValue(lbl, val, VCardCodec.hebrewLabelToPhoneType(lbl)));
                        }
                    }

                    draft.emails.clear();
                    for (EditText er : emailRows) {
                        String val = er.getText().toString().trim();
                        if (!val.isEmpty()) {
                            draft.emails.add(new VCardCodec.LabeledValue("אישי", val, "HOME"));
                        }
                    }

                    if (draft.fullName.isEmpty() && draft.phones.isEmpty() && draft.emails.isEmpty()) {
                        Toast.makeText(activity, "יש להזין לפחות שם, מספר טלפון או דוא״ל", Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (isNew || indexInAll < 0 || indexInAll >= allContacts.size()) {
                        allContacts.add(0, draft);
                    } else {
                        allContacts.set(indexInAll, draft);
                    }
                    dirty = true;
                    applyFilterAndRefresh();
                    Toast.makeText(activity, "השינוי הוחל — לחץ על V למעלה לשמירת הקובץ", Toast.LENGTH_SHORT).show();
                },
                "ביטול",
                null,
                false
        );
    }

    private static final class PhoneRowRef {
        final EditText et;
        final Button typeBtn;

        PhoneRowRef(EditText et, Button typeBtn) {
            this.et = et;
            this.typeBtn = typeBtn;
        }
    }

    private void addPhoneEditorRow(LinearLayout container, List<PhoneRowRef> tracker, String label, String value, String rawType) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(6);

        final String[] types = {"נייד", "בית", "עבודה", "פקס", "אחר"};
        int startIdx = 0;
        for (int i = 0; i < types.length; i++) {
            if (types[i].equals(label)) {
                startIdx = i;
                break;
            }
        }
        final int[] idxHolder = {startIdx};
        Button btnType = createSmallPillActionButton(types[idxHolder[0]]);
        btnType.setOnClickListener(v -> {
            idxHolder[0] = (idxHolder[0] + 1) % types.length;
            btnType.setText(types[idxHolder[0]]);
        });
        row.addView(btnType);

        EditText etPhone = styleInputEditText(value, "מספר טלפון", InputType.TYPE_CLASS_PHONE);
        etPhone.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        etLp.setMarginStart(dp(6));
        etLp.setMarginEnd(dp(4));
        row.addView(etPhone, etLp);

        final PhoneRowRef ref = new PhoneRowRef(etPhone, btnType);
        tracker.add(ref);

        ImageButton btnDel = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_close, currentTextSecondary, "הסר", 28, 5, v -> {
                    tracker.remove(ref);
                    container.removeView(row);
                });
        row.addView(btnDel);

        container.addView(row, rLp);
    }

    private void addEmailEditorRow(LinearLayout container, List<EditText> tracker, String value) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.bottomMargin = dp(6);

        EditText etMail = styleInputEditText(value, "example@mail.com", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        etMail.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams etLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        etLp.setMarginEnd(dp(4));
        row.addView(etMail, etLp);
        tracker.add(etMail);

        ImageButton btnDel = ThemeHelper.createBorderlessSvgButton(
                activity, R.drawable.ic_close, currentTextSecondary, "הסר", 28, 5, v -> {
                    tracker.remove(etMail);
                    container.removeView(row);
                });
        row.addView(btnDel);
        container.addView(row, rLp);
    }

    private EditText addLabeledInput(LinearLayout parent, String label, String value, int inputType) {
        TextView tvLbl = new TextView(activity);
        tvLbl.setText(label);
        tvLbl.setTextColor(currentTextSecondary);
        tvLbl.setTextSize(ThemeHelper.spScaled(activity, 12f));
        tvLbl.setPadding(0, dp(6), 0, dp(3));
        parent.addView(tvLbl);

        EditText et = styleInputEditText(value, label, inputType);
        parent.addView(et, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private EditText styleInputEditText(String value, String hint, int inputType) {
        boolean dark = ThemeHelper.isDarkSurface(activity, currentTheme);
        EditText et = new EditText(activity);
        et.setText(value == null ? "" : value);
        et.setHint(hint);
        et.setInputType(inputType);
        et.setTextColor(currentTextPrimary);
        et.setHintTextColor(currentTextSecondary);
        et.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
        et.setPadding(dp(10), dp(8), dp(10), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(currentCardColor, dark ? 150 : 210));
        bg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(currentAccent, 95));
        et.setBackground(bg);
        return et;
    }

    private Button createSmallPillActionButton(String text) {
        boolean dark = ThemeHelper.isDarkSurface(activity, currentTheme);
        Button btn = new Button(activity);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextSize(ThemeHelper.spScaled(activity, 11.5f));
        btn.setTextColor(currentAccent);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        btn.setMinWidth(0);
        btn.setMinimumWidth(0);
        btn.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(ColorUtils.setAlphaComponent(currentAccent, dark ? 34 : 20));
        bg.setStroke(Math.max(1, dp(1)), ColorUtils.setAlphaComponent(currentAccent, 95));
        btn.setBackground(bg);
        btn.setStateListAnimator(null);
        return btn;
    }

    private void confirmDeleteContact(VCardCodec.VCardContact contact) {
        ThemedDialogHelper.showCustomDialog(
                activity,
                "מחיקת איש קשר",
                "האם להסיר את \"" + contact.getDisplayName() + "\" מהקובץ?",
                null,
                "מחק",
                () -> {
                    allContacts.remove(contact);
                    dirty = true;
                    applyFilterAndRefresh();
                },
                "ביטול",
                null,
                true
        );
    }

    private void copyToClipboard(String label, String text) {
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
            Toast.makeText(activity, "הועתק: " + text, Toast.LENGTH_SHORT).show();
        }
    }

    private void dialPhone(String number) {
        try {
            Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
            activity.startActivity(intent);
        } catch (Throwable t) {
            copyToClipboard("טלפון", number);
        }
    }

    private void sendEmail(String email) {
        try {
            Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(email)));
            activity.startActivity(intent);
        } catch (Throwable t) {
            copyToClipboard("דוא״ל", email);
        }
    }

    private int dp(float v) {
        return ViewerUiHelper.dp(activity, v);
    }

    private final class ContactsAdapter extends RecyclerView.Adapter<ContactsAdapter.ContactVH> {

        @NonNull
        @Override
        public ContactVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(activity);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            card.setBackground(ThemeHelper.createGlassCardBackground(activity, currentTheme, 15f, false, false));
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            card.setLayoutParams(lp);
            return new ContactVH(card);
        }

        @Override
        public void onBindViewHolder(@NonNull ContactVH holder, int position) {
            holder.bind(filteredContacts.get(position));
        }

        @Override
        public int getItemCount() {
            return filteredContacts.size();
        }

        final class ContactVH extends RecyclerView.ViewHolder {
            final LinearLayout rootCard;

            ContactVH(LinearLayout card) {
                super(card);
                this.rootCard = card;
            }

            void bind(VCardCodec.VCardContact contact) {
                rootCard.removeAllViews();
                boolean dark = ThemeHelper.isDarkSurface(activity, currentTheme);
                boolean selecting = multiSelect.isActive();
                boolean selected = selecting && multiSelect.isSelected(contact);

                rootCard.setBackground(ThemeHelper.createGlassCardBackground(
                        activity, currentTheme, 15f, selected, selected));

                rootCard.setOnClickListener(v -> {
                    if (multiSelect.isActive()) {
                        multiSelect.toggle(contact);
                        updateHeaderModeAndControls();
                        notifyItemChanged(getAdapterPosition());
                    }
                });
                rootCard.setOnLongClickListener(v -> {
                    if (!multiSelect.isActive()) {
                        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                        enterMultiSelectMode(contact);
                        return true;
                    }
                    return false;
                });

                // שורת פתיחה: סימון בחירה (במצב בחירה מרובה) + אוואטר + שם + תפקיד/ארגון + כפתורי עריכה ומחיקה
                LinearLayout topRow = new LinearLayout(activity);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                if (selecting) {
                    FrameLayout checkBadge = new FrameLayout(activity);
                    GradientDrawable chkBg = new GradientDrawable();
                    chkBg.setShape(GradientDrawable.OVAL);
                    if (selected) {
                        chkBg.setColor(currentAccent);
                        chkBg.setStroke(dp(2), currentAccent);
                    } else {
                        chkBg.setColor(Color.TRANSPARENT);
                        chkBg.setStroke(dp(2), ColorUtils.setAlphaComponent(currentTextSecondary, 180));
                    }
                    checkBadge.setBackground(chkBg);
                    if (selected) {
                        ImageView ivChk = new ImageView(activity);
                        ivChk.setImageResource(R.drawable.ic_check);
                        ivChk.setColorFilter(ThemeHelper.getOnAccentTextColor(currentAccent));
                        FrameLayout.LayoutParams icLp = new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER);
                        checkBadge.addView(ivChk, icLp);
                    }
                    LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(dp(24), dp(24));
                    cbLp.setMarginEnd(dp(10));
                    topRow.addView(checkBadge, cbLp);
                }

                TextView tvAvatar = new TextView(activity);
                tvAvatar.setText(contact.getInitials());
                tvAvatar.setTextColor(ThemeHelper.getOnAccentTextColor(currentAccent));
                tvAvatar.setTextSize(14f);
                tvAvatar.setTypeface(Typeface.DEFAULT_BOLD);
                tvAvatar.setGravity(Gravity.CENTER);
                GradientDrawable avBg = new GradientDrawable();
                avBg.setShape(GradientDrawable.OVAL);
                avBg.setColor(currentAccent);
                tvAvatar.setBackground(avBg);
                LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(40), dp(40));
                avLp.setMarginEnd(dp(10));
                topRow.addView(tvAvatar, avLp);

                LinearLayout titleCol = new LinearLayout(activity);
                titleCol.setOrientation(LinearLayout.VERTICAL);

                TextView tvName = new TextView(activity);
                tvName.setText(ThemeHelper.formatBidiRtlText(contact.getDisplayName()));
                tvName.setTextColor(currentTextPrimary);
                tvName.setTextSize(ThemeHelper.spScaled(activity, 14.5f));
                tvName.setTypeface(Typeface.DEFAULT_BOLD);
                ThemeHelper.applySmartRtlText(tvName);
                titleCol.addView(tvName);

                String sub = "";
                if (!contact.organization.isEmpty() && !contact.jobTitle.isEmpty()) {
                    sub = contact.jobTitle + " • " + contact.organization;
                } else if (!contact.organization.isEmpty()) {
                    sub = contact.organization;
                } else if (!contact.jobTitle.isEmpty()) {
                    sub = contact.jobTitle;
                }
                if (!sub.isEmpty()) {
                    TextView tvSub = new TextView(activity);
                    tvSub.setText(ThemeHelper.formatBidiRtlText(sub));
                    tvSub.setTextColor(currentTextSecondary);
                    tvSub.setTextSize(ThemeHelper.spScaled(activity, 12f));
                    ThemeHelper.applySmartRtlText(tvSub);
                    titleCol.addView(tvSub);
                }
                topRow.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                if (!selecting) {
                    ImageButton btnEdit = ThemeHelper.createBorderlessSvgButton(
                            activity, R.drawable.ic_edit_pencil, currentAccent, "ערוך איש קשר", 48, 13,
                            v -> showEditContactDialog(contact, allContacts.indexOf(contact)));
                    topRow.addView(btnEdit);

                    int danger = dark ? Color.parseColor("#F87171") : Color.parseColor("#DC2626");
                    ImageButton btnDel = ThemeHelper.createBorderlessSvgButton(
                            activity, R.drawable.ic_delete, danger, "מחק איש קשר", 48, 13,
                            v -> confirmDeleteContact(contact));
                    topRow.addView(btnDel);
                }

                rootCard.addView(topRow);

                // טלפונים
                for (VCardCodec.LabeledValue phone : contact.phones) {
                    LinearLayout row = createDetailActionRow(
                            phone.label.isEmpty() ? "טלפון" : phone.label,
                            phone.value,
                            true,
                            v -> dialPhone(phone.value),
                            v -> copyToClipboard("טלפון", phone.value)
                    );
                    rootCard.addView(row);
                }

                // אימיילים
                for (VCardCodec.LabeledValue mail : contact.emails) {
                    LinearLayout row = createDetailActionRow(
                            mail.label.isEmpty() ? "דוא״ל" : mail.label,
                            mail.value,
                            true,
                            v -> sendEmail(mail.value),
                            v -> copyToClipboard("דוא״ל", mail.value)
                    );
                    rootCard.addView(row);
                }

                // כתובת והערות
                if (!contact.address.isEmpty()) {
                    rootCard.addView(createDetailActionRow("כתובת", contact.address, false,
                            v -> copyToClipboard("כתובת", contact.address),
                            v -> copyToClipboard("כתובת", contact.address)));
                }
                if (!contact.note.isEmpty()) {
                    rootCard.addView(createDetailActionRow("הערה", contact.note, false,
                            v -> copyToClipboard("הערה", contact.note),
                            v -> copyToClipboard("הערה", contact.note)));
                }
            }

            private LinearLayout createDetailActionRow(
                    String badgeLabel,
                    String valueText,
                    boolean ltrValue,
                    View.OnClickListener onMainClick,
                    View.OnClickListener onCopyClick
            ) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(4), dp(6), dp(2), dp(4));

                TextView tvTag = new TextView(activity);
                tvTag.setText(badgeLabel);
                tvTag.setTextColor(currentAccent);
                tvTag.setTextSize(ThemeHelper.spScaled(activity, 11f));
                tvTag.setTypeface(Typeface.DEFAULT_BOLD);
                tvTag.setPadding(dp(8), dp(2), dp(8), dp(2));
                GradientDrawable tagBg = new GradientDrawable();
                tagBg.setCornerRadius(dp(8));
                tagBg.setColor(ColorUtils.setAlphaComponent(currentAccent, 24));
                tvTag.setBackground(tagBg);
                LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tagLp.setMarginEnd(dp(8));
                row.addView(tvTag, tagLp);

                TextView tvVal = new TextView(activity);
                if (ltrValue) {
                    tvVal.setText(valueText);
                    tvVal.setTextDirection(View.TEXT_DIRECTION_LTR);
                    tvVal.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
                } else {
                    tvVal.setText(ThemeHelper.formatBidiRtlText(valueText));
                    ThemeHelper.applySmartRtlText(tvVal);
                }
                tvVal.setTextColor(currentTextPrimary);
                tvVal.setTextSize(ThemeHelper.spScaled(activity, 13.5f));
                tvVal.setOnClickListener(v -> {
                    if (multiSelect.isActive()) {
                        rootCard.performClick();
                    } else if (onMainClick != null) {
                        onMainClick.onClick(v);
                    }
                });
                row.addView(tvVal, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                ImageButton btnCopy = ThemeHelper.createBorderlessSvgButton(
                        activity, R.drawable.ic_copy, currentTextSecondary, "העתק", 40, 10, onCopyClick);
                btnCopy.setVisibility(multiSelect.isActive() ? View.GONE : View.VISIBLE);
                row.addView(btnCopy);
                return row;
            }
        }
    }
}
