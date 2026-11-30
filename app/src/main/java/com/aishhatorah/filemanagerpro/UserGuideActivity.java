package com.aishhatorah.filemanagerpro;

import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * מדריך למשתמש בעיצוב זכוכית אטומה ונוחה לקריאה מעל רקע מטושטש,
 * עם כותרת מעוגלת כלפי מעלה, מקש חזרה באייקון SVG בלבד ומספר גירסה אמיתי.
 */
public class UserGuideActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int theme = PrefsManager.getThemeMode(this);
        ThemeHelper.applyWindowStatusBar(this, theme);
        int textPrimary = ThemeHelper.getPrimaryTextColor(this, theme);
        int textSecondary = ThemeHelper.getSecondaryTextColor(this, theme);
        int accent = ThemeHelper.getAccentColor(this, theme);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        ThemeHelper.applyWallpaperBackdrop(this, root, theme);

        // כותרת מעוגלת כלפי מעלה ללא תמונת רקע בתוכה
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(10), dp(10), dp(14), dp(12));
        ThemeHelper.applyCurvedHeaderStyle(this, topBar, theme);

        ImageButton btnBack = ThemeHelper.createBorderlessSvgButton(
                this, R.drawable.ic_arrow_back, accent, "חזרה", 40, 8, v -> finish());
        topBar.addView(btnBack);

        ImageView heroIcon = new ImageView(this);
        heroIcon.setImageResource(R.drawable.ic_app_logo);
        int iconPx = dp(32);
        LinearLayout.LayoutParams hIcLp = new LinearLayout.LayoutParams(iconPx, iconPx);
        hIcLp.setMarginStart(dp(6));
        hIcLp.setMarginEnd(dp(10));
        topBar.addView(heroIcon, hIcLp);

        LinearLayout headerText = new LinearLayout(this);
        headerText.setOrientation(LinearLayout.VERTICAL);

        TextView tvHeader = new TextView(this);
        tvHeader.setText("מדריך ורשיון שימוש");
        tvHeader.setTextSize(ThemeHelper.spScaled(this, 17f));
        tvHeader.setTypeface(Typeface.DEFAULT_BOLD);
        tvHeader.setTextColor(textPrimary);
        headerText.addView(tvHeader);

        TextView tvSub = new TextView(this);
        tvSub.setText("File Manager Pro " + BuildConfig.VERSION_NAME);
        tvSub.setTextSize(ThemeHelper.spScaled(this, 12.5f));
        tvSub.setTextColor(textSecondary);
        headerText.addView(tvSub);

        topBar.addView(headerText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(topBar);

        ScrollView mainScroll = new ScrollView(this);
        LinearLayout bodyOuter = new LinearLayout(this);
        bodyOuter.setOrientation(LinearLayout.VERTICAL);
        bodyOuter.setGravity(Gravity.CENTER_HORIZONTAL);
        bodyOuter.setPadding(dp(14), dp(12), dp(14), dp(24));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int bodyW = ThemeHelper.isCompactLandscape(this)
                ? Math.min(screenW - dp(28), dp(680))
                : ViewGroup.LayoutParams.MATCH_PARENT;
        bodyOuter.addView(body, new LinearLayout.LayoutParams(bodyW, ViewGroup.LayoutParams.WRAP_CONTENT));

        addGuideCard(body, theme, textPrimary, accent,
                "1. ניווט מהיר, חיפוש ממוקד, כניסה מהירה ו-USB OTG",
                "• הקש על כל חלק בשורת הנתיב העליונה כדי לקפוץ ישר לתיקיית האב.\n"
                        + "• חיפוש בתוך תיקייה או קטגוריה סורק אך ורק את הפריטים באותה תיקייה או קטגוריה.\n"
                        + "• בחיבור כונן USB OTG או כרטיס SD תופיע כרטיסייה מתאימה; בלחיצה ארוכה ייפתח תפריט צף לפתיחה או להוצאה בטוחה מבלי להזיז את הסמלים.\n"
                        + "• צורת המיון שתבחר בתפריט נשמרת לכל תיקייה בנפרד; שינוי ברירת המחדל לכל המכשיר מתבצע במסך ההגדרות.");

        addGuideCard(body, theme, textPrimary, accent,
                "2. בחירה מרובה, אפליקציות, גיבוי APKS ואבחון",
                "• לחיצה ארוכה על קובץ או החלקה לצד מכניסות למצב בחירה מרובה; את הווילון התחתון ניתן להרחיב בהחלקה למעלה ולצמצם בהחלקה למטה.\n"
                        + "• קטגוריית האפליקציות מחולקת לשתי כרטיסיות: 'קבצי APK במכשיר' ו'אפליקציות מותקנות' (עם חץ לפתיחת בועת סינון 'הצג גם מערכת' ומיון לפי זמן התקנה/עדכון).\n"
                        + "• גיבוי אפליקציות נשמר כברירת מחדל ל-backups/apps בכרטיס ה-SD (או באחסון הפנימי), תומך גם באפליקציות מפוצלות כ-.apks ומסמן תג גיבוי בפינת הסמל (ירוק לעדכני ואדום לגיבוי ישן).\n"
                        + "• בלחיצה על APK או APKS תוצג השוואת גירסה מול הגירסה המותקנת (כולל חבילות מפוצלות), וכפתור 'הצג מקור' הפותח ישירות את עץ הקבצים.");

        addGuideCard(body, theme, textPrimary, accent,
                "3. מציג PDF, SVG, גופנים, אייקוני קבצים ועורך קוד",
                "• מציג ה-PDF נפתח בתצוגה מלאה עם סרגלים צפים שמוסתרים וחוזרים בלחיצה במרכז המסך; בפתיחת מסמכים וקוד כבדים מוצג גלגל טעינה עם כפתור 'ביטול' צף.\n"
                        + "• קובצי SVG מציגים תצוגה מקדימה ברשימה ותומכים במצב מחוות ובצפייה בקוד המקור; קובצי גופן (.ttf/.otf/.ttc) נפתחים בתצוגת גופנים ייעודית.\n"
                        + "• אייקונים מותאמים לכל סוגי הקבצים כולל בינאריים (BIN/IMG/ISO, EXE/DLL ומסדי נתונים).\n"
                        + "• עורך הקוד כולל צביעת תחביר משופרת לכל שפה, מספרי שורות, Undo/Redo, חיפוש והחלפה, זום באצבעות, Markdown וגיבוי אוטומטי (.bak).");

        addGuideCard(body, theme, textPrimary, accent,
                "4. נגנים, עריכת תמונה בחיתוך חופשי, בועת שמע ומחוות",
                "• עורך התמונות כולל כלי חיתוך חופשי ע\"י אחיזה והזזה של קצוות ופינות התמונה.\n"
                        + "• מציגי התמונות והווידאו פועלים בסגנון צף נקי על כל המסך והותאמו גם למסכים קטנים ולמסכים לרוחב (כולל בקרי רחפן DJI).\n"
                        + "• ניתן לשלוט בנפרד בכל מחווה בהגדרות, לגרור את בועת המוזיקה התחתונה לפתיחה רציפה, ולסדר תור ניגון בגרירה.");

        addGuideCard(body, theme, textPrimary, accent,
                "5. הגדרות מאורגנות, אודות, נטפרי וייצוא לוגים",
                "• מסך ההגדרות מאורגן באקורדיונים לפי קבוצות נושאיות, עם 12 ערכות נושא, 16 צבעי דגש וסידור קטגוריות הבית בגרירה ידנית.\n"
                        + "• כלל הטקסטים באפליקציה מותאמים ביישור Smart RTL גם לאנגלית ושמות קבצים משולבים.\n"
                        + "• עדכונים מ-GitHub תומכים בתעודת נטפרי (מוגבל מאובטחת לדומייני GitHub בלבד), וביומן האבחון ניתן לייצא קובץ לוג מרוכז או לשלוח דיווח נקי מפרטים מזהים.");

        addGuideCard(body, theme, textPrimary, accent,
                "6. קובצי .tok, חלון התקדמות עם ביטול, חילוץ מאורגן ו-GIF",
                "• בכל פעולת קבצים, ארכיון, המרת וידאו/אודיו או GIF מוצג חלון התקדמות הכולל כפתורי 'ביטול' ו'הסתר'. לאחר הסתרה ניתן ללחוץ על ההתראה בווילון כדי לפתוח מחדש את חלון ההתקדמות.\n"
                        + "• חיבור או ניתוק של כונני USB OTG וכרטיסי SD מזוהה אוטומטית ומיידית במסך הבית ובדפדפן הקבצים.\n"
                        + "• לפני חילוץ ארכיון מוצג חלון אישור עם מספר הקבצים שיחולצו ואפשרות לבחור בין 'ביטול', 'חלץ כאן' או 'בחירת מיקום' מתוך בורר התיקיות.\n"
                        + "• פתיחת קובצי .tok (תוכנת העימוד — JSON דחוס של מניפסט, הגדרות וטקסט) נתמכת במלואה במציג המסמכים.\n"
                        + "• מנוע פירוק ויצירת ה-GIF תומך בהגדרות איכות ומהירות, פלטת צבעים משופרת, דחיסת LZW אמיתית וביטול בכל שלב.");

        addGuideCard(body, theme, textPrimary, accent,
                "7. רשיון שימוש — שימוש אישי ולא מסחרי בלבד",
                "• אפליקציה זו (File Manager Pro) מופצת לשימוש אישי ופרטי בלבד (Personal / Non-Commercial Use Only) ללא תשלום.\n"
                        + "• חל איסור מוחלט לעשות כל שימוש מסחרי באפליקציה, בקוד המקור שלה, בממשקיה או בחלקים ממנה — לרבות מכירה, השכרה, שימוש עסקי/ארגוני או הפצה כחלק ממוצר מסחרי — ללא פנייה מוקדמת וקבלת אישור מפורש בכתב מאת המפתח (@אש התורה).\n"
                        + "• שימוש פרטי ויצירת עותק אישי מותרים בכפוף לשמירת זכויות היוצרים, ציון הקרדיט למפתח ושמירה על תנאי רשיון זה (קובץ LICENSE במאגר).");

        mainScroll.addView(bodyOuter);
        root.addView(mainScroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                getResources().getDisplayMetrics()
        ));
    }

    private void addGuideCard(LinearLayout parent, int theme, int textPrimary, int accent,
                              String title, String content) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        card.setBackground(ThemeHelper.createGlassCardBackground(this, theme, 16f, true, false));
        card.setElevation(dp(2));

        TextView tvHdr = new TextView(this);
        tvHdr.setText(ThemeHelper.formatBidiRtlText(title));
        tvHdr.setTextColor(accent);
        tvHdr.setTextSize(ThemeHelper.spScaled(this, 15f));
        tvHdr.setTypeface(Typeface.DEFAULT_BOLD);
        tvHdr.setPadding(0, 0, 0, dp(6));
        ThemeHelper.applySmartRtlText(tvHdr);
        card.addView(tvHdr);

        TextView tvBody = new TextView(this);
        tvBody.setText(ThemeHelper.formatBidiRtlText(content));
        tvBody.setTextColor(textPrimary);
        tvBody.setTextSize(ThemeHelper.spScaled(this, 13.5f));
        tvBody.setLineSpacing(dp(2), 1.2f);
        ThemeHelper.applySmartRtlText(tvBody);
        card.addView(tvBody);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        parent.addView(card, lp);
    }
}
