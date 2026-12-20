package com.lines.app;

import java.util.HashMap;
import java.util.Map;

/**
 * English display names for Hebrew data values (stop names, destinations,
 * operators) when the interface language is English.
 *
 * The live feed already carries official English names, and those are
 * preferred wherever present. This class is the fallback for timetable
 * data and cached signs that only have Hebrew: known operators, cities
 * and common transit words are translated properly, and anything else
 * is transliterated letter by letter so it stays readable in English.
 * The original Hebrew value is never changed; direction filtering keeps
 * comparing the original.
 */
public final class NameTranslator {

    private NameTranslator() {
    }

    private static final Map<String, String> PHRASES = new HashMap<>();
    private static final Map<String, String> WORDS = new HashMap<>();

    static {
        // Operators
        WORDS.put("אגד", "Egged");
        WORDS.put("דן", "Dan");
        WORDS.put("קווים", "Kavim");
        WORDS.put("מטרופולין", "Metropoline");
        WORDS.put("סופרבוס", "Superbus");
        WORDS.put("אפיקים", "Afikim");
        WORDS.put("תנופה", "Tnufa");
        WORDS.put("גלים", "Galim");
        WORDS.put("נתיב", "Nateev");
        WORDS.put("אקספרס", "Express");
        WORDS.put("רכבת", "Railway");
        WORDS.put("ישראל", "Israel");
        // Common transit words
        WORDS.put("צומת", "Junction");
        WORDS.put("מרכז", "Center");
        WORDS.put("מרכזית", "Central");
        WORDS.put("תחנה", "Station");
        WORDS.put("תחנת", "Station");
        WORDS.put("מסוף", "Terminal");
        WORDS.put("שדרות", "Blvd");
        WORDS.put("שד׳", "Blvd");
        WORDS.put("רחוב", "St");
        WORDS.put("רח׳", "St");
        WORDS.put("דרך", "Road");
        WORDS.put("כיכר", "Square");
        WORDS.put("גשר", "Bridge");
        WORDS.put("מחלף", "Interchange");
        WORDS.put("הורדה", "Disembarking");
        WORDS.put("תחבורתי", "Transport");
        WORDS.put("תחבורתית", "Transport");
        WORDS.put("הארזים", "HaArazim");
        WORDS.put("אמפיתאטרון", "Amphitheater");
        WORDS.put("אוניברסיטה", "University");
        WORDS.put("בית", "Beit");
        WORDS.put("חולים", "Hospital");
        WORDS.put("שוק", "Market");
        WORDS.put("קניון", "Mall");
        WORDS.put("גבעת", "Givat");
        WORDS.put("הר", "Har");
        WORDS.put("קרית", "Kiryat");
        WORDS.put("קריית", "Kiryat");
        WORDS.put("שכונת", "Neighborhood");
        WORDS.put("שכונה", "Neighborhood");
        WORDS.put("צפון", "North");
        WORDS.put("דרום", "South");
        WORDS.put("מזרח", "East");
        WORDS.put("מערב", "West");
        WORDS.put("חדשה", "New");
        WORDS.put("חדש", "New");
        // Cities and well-known places
        PHRASES.put("תל אביב", "Tel Aviv");
        PHRASES.put("באר שבע", "Beersheba");
        PHRASES.put("בית שמש", "Beit Shemesh");
        PHRASES.put("ראשון לציון", "Rishon LeZion");
        PHRASES.put("פתח תקווה", "Petah Tikva");
        PHRASES.put("פתח תקוה", "Petah Tikva");
        PHRASES.put("רמת גן", "Ramat Gan");
        PHRASES.put("בני ברק", "Bnei Brak");
        PHRASES.put("בת ים", "Bat Yam");
        PHRASES.put("כפר סבא", "Kfar Saba");
        PHRASES.put("קרית גת", "Kiryat Gat");
        PHRASES.put("קריית גת", "Kiryat Gat");
        PHRASES.put("קרית שמונה", "Kiryat Shmona");
        PHRASES.put("קריית שמונה", "Kiryat Shmona");
        PHRASES.put("גבעת מרדכי", "Givat Mordechai");
        PHRASES.put("מרכז תחבורתי הארזים", "Transport Center HaArazim");
        WORDS.put("ירושלים", "Jerusalem");
        WORDS.put("חיפה", "Haifa");
        WORDS.put("נתניה", "Netanya");
        WORDS.put("אשדוד", "Ashdod");
        WORDS.put("אשקלון", "Ashkelon");
        WORDS.put("הרצליה", "Herzliya");
        WORDS.put("חולון", "Holon");
        WORDS.put("רעננה", "Ra'anana");
        WORDS.put("מודיעין", "Modi'in");
        WORDS.put("לוד", "Lod");
        WORDS.put("רמלה", "Ramla");
        WORDS.put("עכו", "Acre");
        WORDS.put("נהריה", "Nahariya");
        WORDS.put("טבריה", "Tiberias");
        WORDS.put("צפת", "Safed");
        WORDS.put("אילת", "Eilat");
        WORDS.put("רחובות", "Rehovot");
        WORDS.put("הוד", "Hod");
        WORDS.put("השרון", "HaSharon");
        WORDS.put("גבעתיים", "Givatayim");
        WORDS.put("רמת", "Ramat");
        WORDS.put("מרדכי", "Mordechai");
        WORDS.put("בייט", "Beyth");
    }

    /** True when the text contains Hebrew letters. */
    static boolean hasHebrew(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u05D0' && c <= '\u05EA') {
                return true;
            }
        }
        return false;
    }

    /**
     * English rendering of a Hebrew name: phrase dictionary first, then
     * per-word translation, then transliteration. Latin text, digits and
     * separators pass through untouched.
     */
    public static String toEnglish(String hebrew) {
        if (hebrew == null || !hasHebrew(hebrew)) {
            return hebrew;
        }
        String text = hebrew.trim();
        String phrase = PHRASES.get(text);
        if (phrase != null) {
            return phrase;
        }
        // Keep separators (/ - ,) as their own tokens so structure stays.
        String[] parts = text.split("(?<=[\\s/\\-,])|(?=[\\s/\\-,])");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!hasHebrew(part)) {
                out.append(part);
                continue;
            }
            String word = WORDS.get(part);
            out.append(word != null ? word : transliterate(part));
        }
        return out.toString().trim();
    }

    /** Letter-by-letter Hebrew to Latin transliteration, capitalized. */
    static String transliterate(String word) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            switch (c) {
                case 'א': sb.append(i == 0 ? "A" : "a"); break;
                case 'ב': sb.append('v'); break;
                case 'ג': sb.append('g'); break;
                case 'ד': sb.append('d'); break;
                case 'ה': if (i < word.length() - 1) sb.append('h'); break;
                case 'ו': sb.append('o'); break;
                case 'ז': sb.append('z'); break;
                case 'ח': sb.append("ch"); break;
                case 'ט': sb.append('t'); break;
                case 'י': sb.append('i'); break;
                case 'כ': case 'ך': sb.append("kh"); break;
                case 'ל': sb.append('l'); break;
                case 'מ': case 'ם': sb.append('m'); break;
                case 'נ': case 'ן': sb.append('n'); break;
                case 'ס': sb.append('s'); break;
                case 'ע': break;
                case 'פ': case 'ף': sb.append('f'); break;
                case 'צ': case 'ץ': sb.append("tz"); break;
                case 'ק': sb.append('k'); break;
                case 'ר': sb.append('r'); break;
                case 'ש': sb.append("sh"); break;
                case 'ת': sb.append('t'); break;
                default: sb.append(c); break;
            }
        }
        if (sb.length() == 0) {
            return word;
        }
        sb.setCharAt(0, Character.toUpperCase(sb.charAt(0)));
        return sb.toString();
    }
}
