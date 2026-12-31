package com.reviewremote.helper.wording;

import static com.reviewremote.helper.wording.Mark.BOLD;
import static com.reviewremote.helper.wording.Mark.BOLD_END;
import static com.reviewremote.helper.wording.Mark.LANGUAGE;
import static com.reviewremote.helper.wording.Mark.LAST_LANGUAGE;

import com.reviewremote.helper.wording.LanguageGuesser.Run;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The words of a side that the card itself gives a language: &lt;span lang="es"&gt;once&lt;/span&gt;. That is explicit,
 * so it wins over any guess.
 *
 * While the HTML becomes lines, a {@link Mark#LANGUAGE} character stands before each such word. Then the characters are
 * taken out, because the many patterns that work on a line wouldn't match with them in it, and only a list of words is
 * kept: the third "once" that is read has the language of the third "once" on the card. If the second one was in a
 * note that isn't read, that is wrong, but only on a card that has the same word with and without a language.
 */
final class LanguageMarks {
    private static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9-]*)" + CardText.REST_OF_TAG);
    private static final Pattern LANGUAGE_ATTRIBUTE = Pattern.compile("(?i)\\slang\\s*=\\s*[\"']?([a-z]{2,3})\\b");
    /** Elements without an end tag. */
    private static final Pattern EMPTY_ELEMENT = Pattern.compile("(?i)br|hr|img|input|wbr|col|source|track|embed|area");
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern WORD_OR_MARK = Pattern.compile("[" + LANGUAGE + "-" + LAST_LANGUAGE + "]|" + WORD);
    /** As much as a very clear word has in {@link LanguageGuesser}. */
    private static final double WORD_SCORE = 3.5;

    /** The side without the characters. */
    final List<String> lines = new ArrayList<>();
    /** The language of each time that a word is on the side, or UNCLEAR if the card doesn't say. */
    private final Map<String, List<TextLanguage>> languages = new HashMap<>();
    private final Map<String, Integer> timesRead = new HashMap<>();
    private final Set<TextLanguage> given = EnumSet.noneOf(TextLanguage.class);

    LanguageMarks(List<String> markedLines) {
        for (String marked : markedLines) {
            StringBuilder line = new StringBuilder(), plain = new StringBuilder();
            Map<Integer, TextLanguage> languageAt = new HashMap<>();
            for (char c : marked.toCharArray()) {
                if (c >= LANGUAGE && c <= LAST_LANGUAGE) {
                    languageAt.put(plain.length(), TextLanguage.values()[c - LANGUAGE]);
                    continue;
                }
                line.append(c);
                // A word can be partly in bold.
                if (BOLD.indexOf(c) < 0 && BOLD_END.indexOf(c) < 0) plain.append(c);
            }
            given.addAll(languageAt.values());
            lines.add(line.toString());
            Matcher m = WORD.matcher(plain);
            while (m.find()) {
                TextLanguage language = languageAt.get(m.start());
                String word = key(m.group());
                if (!languages.containsKey(word)) languages.put(word, new ArrayList<TextLanguage>());
                languages.get(word).add(language == null ? TextLanguage.UNCLEAR : language);
            }
        }
    }

    private static String key(String word) {
        return word.toLowerCase(Locale.ROOT);
    }

    // ---- from the HTML

    /** The HTML with a character wherever the language changes. Languages other than the card's two are left alone. */
    static String inHtml(String html, LanguagePair pair) {
        if (!LANGUAGE_ATTRIBUTE.matcher(html).find()) return html;
        Deque<String> openTags = new ArrayDeque<>();
        Deque<TextLanguage> openLanguages = new ArrayDeque<>();
        StringBuilder out = new StringBuilder();
        int done = 0;
        Matcher m = TAG.matcher(html);
        while (m.find()) {
            String tag = m.group(2).toLowerCase(Locale.ROOT);
            if (EMPTY_ELEMENT.matcher(tag).matches()) continue;
            TextLanguage before = current(openLanguages);
            if (m.group(1).isEmpty()) {
                Matcher attribute = LANGUAGE_ATTRIBUTE.matcher(m.group());
                TextLanguage language = attribute.find() ? languageOf(attribute.group(1).toLowerCase(Locale.ROOT), pair) : before;
                openTags.push(tag);
                openLanguages.push(language);
            } else if (openTags.contains(tag)) {
                while (!openTags.pop().equals(tag)) openLanguages.pop();
                openLanguages.pop();
            }
            if (current(openLanguages) == before) continue;
            // Inside the element, so that patterns for two tags next to each other still match.
            int at = m.group(1).isEmpty() ? m.end() : m.start();
            out.append(html, done, at).append(character(current(openLanguages)));
            done = at;
        }
        return out.append(html, done, html.length()).toString();
    }

    private static TextLanguage current(Deque<TextLanguage> openLanguages) {
        return openLanguages.isEmpty() ? TextLanguage.UNCLEAR : openLanguages.peek();
    }

    private static TextLanguage languageOf(String code, LanguagePair pair) {
        if (code.equals(pair.home)) return TextLanguage.HOME;
        if (code.equals("mi") && pair.homeIsEnglish()) return TextLanguage.MI;
        return code.equals(pair.deck) && pair.isLanguageDeck ? TextLanguage.DECK : TextLanguage.UNCLEAR;
    }

    private static char character(TextLanguage language) {
        return (char) (LANGUAGE + language.ordinal());
    }

    /** The text with a character before each word that has a language, instead of only where it changes. */
    static String onWords(String text) {
        Matcher m = WORD_OR_MARK.matcher(text);
        StringBuilder out = new StringBuilder();
        TextLanguage language = TextLanguage.UNCLEAR;
        int done = 0;
        while (m.find()) {
            char first = text.charAt(m.start());
            boolean isMark = first >= LANGUAGE && first <= LAST_LANGUAGE;
            out.append(text, done, m.start());
            if (isMark) language = TextLanguage.values()[first - LANGUAGE];
            else if (language != TextLanguage.UNCLEAR) out.append(character(language));
            done = isMark ? m.end() : m.start();
        }
        return out.append(text, done, text.length()).toString();
    }

    // ---- for the reading

    /** The text without the words that always have a language on this side. */
    String unmarked(String text) {
        if (given.isEmpty()) return text;
        Matcher m = WORD.matcher(text);
        StringBuffer out = new StringBuffer();
        while (m.find()) if (alwaysIs(m.group()) != TextLanguage.UNCLEAR) m.appendReplacement(out, " ");
        return m.appendTail(out).toString();
    }

    /** What the words that {@link #unmarked} leaves out say about the text's language, as a score of {@link LanguageGuesser}. */
    double score(String text, LanguagePair pair) {
        TextLanguage taught = pair.isMi ? TextLanguage.MI : TextLanguage.DECK;
        double sum = 0;
        Matcher m = WORD.matcher(given.isEmpty() ? "" : text);
        while (m.find()) {
            TextLanguage language = alwaysIs(m.group());
            if (language == TextLanguage.HOME) sum -= WORD_SCORE;
            else if (language == taught) sum += WORD_SCORE;
        }
        return sum;
    }

    /**
     * The language that words without one lean to, on a side that is in sideLanguage. Whoever marks the Spanish words has
     * left the others because they aren't Spanish, unless they clearly are. unmarkedLanguage: what those others look like.
     */
    TextLanguage leanOfOthers(TextLanguage sideLanguage, TextLanguage unmarkedLanguage) {
        if (given.size() != 1) return sideLanguage;
        if (unmarkedLanguage != TextLanguage.UNCLEAR) return unmarkedLanguage;
        return given.contains(TextLanguage.HOME) ? TextLanguage.DECK : TextLanguage.HOME;
    }

    private TextLanguage alwaysIs(String word) {
        List<TextLanguage> all = languages.get(key(word));
        if (all == null) return TextLanguage.UNCLEAR;
        for (TextLanguage language : all) if (language != all.get(0)) return TextLanguage.UNCLEAR;
        return all.get(0);
    }

    /**
     * Splits a text that is about to be read where its language is given. The other parts are UNCLEAR. Call it once for
     * each text, in the order of the card.
     */
    List<Run> runs(String text) {
        List<Run> runs = new ArrayList<>();
        if (given.isEmpty()) {
            runs.add(new Run(text, TextLanguage.UNCLEAR));
            return runs;
        }
        List<Integer> starts = new ArrayList<>(), ends = new ArrayList<>();
        List<TextLanguage> found = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            starts.add(m.start());
            ends.add(m.end());
            found.add(nextLanguage(m.group()));
        }
        for (int i = 0; i < found.size(); i++) {
            if (found.get(i) != null) continue;
            // The app's own word, such as "plus" for "+": it belongs to a sentence that goes on after it.
            TextLanguage before = i == 0 ? null : found.get(i - 1), after = null;
            for (int j = i + 1; j < found.size() && after == null; j++) after = found.get(j);
            found.set(i, before != null && before == after ? before : TextLanguage.UNCLEAR);
        }
        int from = 0;
        for (int i = 1; i < found.size(); i++) {
            if (found.get(i) == found.get(i - 1)) continue;
            // A full stop belongs to the word before it and "¿" to the one after. "+" is said in the language of the
            // words that aren't marked.
            int to, end = ends.get(i - 1), space = text.indexOf(' ', end);
            if (space < 0 || space > starts.get(i)) to = end;
            else to = found.get(i) == TextLanguage.UNCLEAR ? space : text.lastIndexOf(' ', starts.get(i)) + 1;
            runs.add(new Run(text.substring(from, to), found.get(i - 1)));
            from = to;
        }
        runs.add(new Run(text.substring(from), found.isEmpty() ? TextLanguage.UNCLEAR : found.get(found.size() - 1)));
        return runs;
    }

    /** The language that the card gives this word, UNCLEAR if it doesn't, or null if the word isn't on the card. */
    private TextLanguage nextLanguage(String word) {
        String key = key(word);
        List<TextLanguage> all = languages.get(key);
        if (all == null) return null;
        int times = timesRead.containsKey(key) ? timesRead.get(key) : 0;
        timesRead.put(key, times + 1);
        return all.get(Math.min(times, all.size() - 1));
    }
}
