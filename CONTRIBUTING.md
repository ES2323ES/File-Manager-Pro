# תרומה לפרויקט — Contributing to File Manager Pro

תודה על הרצון לתרום ל-**File Manager Pro**! לפני פתיחת Pull Request או הצעת שינויים, נא לקרוא בקצרה את הכללים הבאים (ופירוט טכני נוסף בקובץ `AGENTS.md`).

---

## כללי יסוד בתרומה

1. **שימוש אישי ולא מסחרי:** כל קוד הנתרם לפרויקט כפוף לתנאי הרישוי בקובץ `LICENSE` (שימוש אישי ולא מסחרי בלבד, עם שמירת קרדיט `@אש התורה`).
2. **שמירה על פרטיות ואופליין:** אין להוסיף גישות רשת חדשות, ספריות מעקב, אנליטיקה או פרסומות.
3. **עברית תקינה, Smart RTL ו-SVG בלבד:** אין להוסיף אימוג'ים בממשק או בקוד; השתמשו באייקוני SVG ובהתאמות `ThemeHelper.formatBidiRtlText` + `applySmartRtlText`.
4. **עדכון `CHANGELOG.md`:** כל שינוי הפונה למשתמש מחייב עדכון מסודר בסעיפי `תיאור מקוצר`, `תיאור כללי`, `תכונות חדשות` ו`תיקוני באגים`, ואימות באמצעות:
   ```bash
   python3 scripts/changelog_tool.py --validate --generate-assets
   ```
5. **בדיקות מקומיות חובה לפני Pull Request:**
   ```bash
   ./gradlew testRegularDebugUnitTest testKosherDebugUnitTest lintRegularRelease lintKosherRelease assembleRegularRelease assembleKosherRelease --no-daemon
   ```
   וודאו שכל קובץ Release APK מפוצל ארכיטקטורה אינו חורג מ-**40 MB**.

---

## דיווח תקלות והצעות שיפור (גם ללא חשבון GitHub)

- מתוך האפליקציה: מסך **אודות -> שגיאות ודיווח** מאפשר:
  - ייצוא לוגים לקובץ נקי מפרטים מזהים (`ייצוא לוגים`).
  - שליחה ושיתוף של התקלה דרך אפליקציות במכשיר, אימייל או טופס מובנה בתוך האפליקציה.
- דרך GitHub: ניתן לפתוח Issue באמצעות התבניות תחת `.github/ISSUE_TEMPLATE/`.
