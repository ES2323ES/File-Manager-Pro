package com.aishhatorah.filemanagerpro.viewer;

import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * מנהל מצב טהור לבחירה מרובה של פריטים (כגון אנשי קשר),
 * כולל תמיכה בסינון פעיל ומחיקה בטוחה במעבר אחד ללא שיבוש אינדקסים.
 */
public final class ContactsMultiSelectState<T> {

    private boolean active = false;
    private final Set<T> selected = Collections.newSetFromMap(new IdentityHashMap<>());

    public boolean isActive() {
        return active;
    }

    public void enter() {
        active = true;
    }

    public void enter(T initialItem) {
        active = true;
        if (initialItem != null) {
            selected.add(initialItem);
        }
    }

    public void exit() {
        active = false;
        selected.clear();
    }

    public boolean isSelected(T item) {
        return item != null && selected.contains(item);
    }

    public void toggle(T item) {
        if (item == null) return;
        if (!selected.add(item)) {
            selected.remove(item);
        }
    }

    public void setSelected(T item, boolean isSelected) {
        if (item == null) return;
        if (isSelected) {
            selected.add(item);
        } else {
            selected.remove(item);
        }
    }

    public int getSelectedCount() {
        return selected.size();
    }

    public int countSelectedIn(Collection<T> displayed) {
        if (displayed == null || displayed.isEmpty() || selected.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (T item : displayed) {
            if (item != null && selected.contains(item)) {
                count++;
            }
        }
        return count;
    }

    public boolean areAllDisplayedSelected(Collection<T> displayed) {
        if (displayed == null || displayed.isEmpty()) {
            return false;
        }
        for (T item : displayed) {
            if (item != null && !selected.contains(item)) {
                return false;
            }
        }
        return true;
    }

    /**
     * מסמן או מבטל סימון של הפריטים המוצגים כרגע בלבד.
     *
     * @return true אם הפריטים המוצגים סומנו כעת, false אם הסימון הוסר מהם.
     */
    public boolean toggleSelectAllDisplayed(Collection<T> displayed) {
        if (displayed == null || displayed.isEmpty()) {
            return false;
        }
        if (areAllDisplayedSelected(displayed)) {
            for (T item : displayed) {
                if (item != null) {
                    selected.remove(item);
                }
            }
            return false;
        } else {
            for (T item : displayed) {
                if (item != null) {
                    selected.add(item);
                }
            }
            return true;
        }
    }

    /**
     * מסיר את כל הפריטים המסומנים מהרשימה המלאה במעבר אחד (ללא שיבוש אינדקסים),
     * מנקה את הבחירה ויוצא ממצב בחירה מרובה.
     */
    public int deleteSelectedFrom(List<T> allItems) {
        if (allItems == null || allItems.isEmpty() || selected.isEmpty()) {
            exit();
            return 0;
        }
        int removed = 0;
        Iterator<T> it = allItems.iterator();
        while (it.hasNext()) {
            T item = it.next();
            if (selected.contains(item)) {
                it.remove();
                removed++;
            }
        }
        exit();
        return removed;
    }
}
