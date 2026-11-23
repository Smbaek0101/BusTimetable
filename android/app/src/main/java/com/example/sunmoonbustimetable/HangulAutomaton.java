package com.example.sunmoonbustimetable;

/**
 * 두벌식 한글 조합기 (앱 안 한글 자판용, Android 의존 없음).
 * 자모를 하나씩 넣으면 "확정된 글자"와 "아직 조합 중인 글자"를 돌려준다.
 * 예: ㅎ → (조합 ㅎ), ㅏ → (조합 하), ㄴ → (조합 한), ㄱ → (조합 핝 아님: 한 + 조합 ㄱ) ...
 */
final class HangulAutomaton {

    /** type/backspace 결과: commit = 조합을 끝내고 확정한 글자, composing = 지금 조합 중인 글자("" = 없음) */
    static final class Result {
        final String commit;
        final String composing;

        Result(String commit, String composing) {
            this.commit = commit;
            this.composing = composing;
        }
    }

    // 유니코드 한글 음절 = 0xAC00 + (초성 * 21 + 중성) * 28 + 종성
    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";
    private static final String JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ";
    private static final String JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ";   // 0 = 받침 없음

    // 겹모음: 앞 모음 + 뒤 모음 → 합친 모음
    private static final String[][] JUNG_PAIRS = {
            {"ㅗ", "ㅏ", "ㅘ"}, {"ㅗ", "ㅐ", "ㅙ"}, {"ㅗ", "ㅣ", "ㅚ"},
            {"ㅜ", "ㅓ", "ㅝ"}, {"ㅜ", "ㅔ", "ㅞ"}, {"ㅜ", "ㅣ", "ㅟ"}, {"ㅡ", "ㅣ", "ㅢ"}};
    // 겹받침: 앞 받침 + 뒤 자음 → 합친 받침
    private static final String[][] JONG_PAIRS = {
            {"ㄱ", "ㅅ", "ㄳ"}, {"ㄴ", "ㅈ", "ㄵ"}, {"ㄴ", "ㅎ", "ㄶ"}, {"ㄹ", "ㄱ", "ㄺ"}, {"ㄹ", "ㅁ", "ㄻ"},
            {"ㄹ", "ㅂ", "ㄼ"}, {"ㄹ", "ㅅ", "ㄽ"}, {"ㄹ", "ㅌ", "ㄾ"}, {"ㄹ", "ㅍ", "ㄿ"}, {"ㄹ", "ㅎ", "ㅀ"},
            {"ㅂ", "ㅅ", "ㅄ"}};

    private char cho;    // 0 = 없음
    private char jung;
    private char jong;

    static boolean isConsonant(char c) {
        return CHO.indexOf(c) >= 0 || JONG.indexOf(c) > 0;
    }

    static boolean isVowel(char c) {
        return JUNG.indexOf(c) >= 0;
    }

    boolean isComposing() {
        return cho != 0 || jung != 0;
    }

    /** 조합을 끝냄 (공백·문장부호 입력, 커서 이동 등). 조합 중이던 글자는 그대로 확정 */
    void reset() {
        cho = jung = jong = 0;
    }

    Result type(char c) {
        if (isVowel(c)) return typeVowel(c);
        if (isConsonant(c)) return typeConsonant(c);
        String done = current();
        reset();
        return new Result(done + c, "");
    }

    private Result typeConsonant(char c) {
        if (cho != 0 && jung != 0 && jong == 0 && JONG.indexOf(c) > 0) {   // 받침 넣기 (ㄸ ㅃ ㅉ 는 받침이 될 수 없음)
            jong = c;
            return new Result("", current());
        }
        if (jong != 0) {
            String pair = pair(JONG_PAIRS, jong, c);                         // 겹받침 (ㄱ+ㅅ = ㄳ ...)
            if (pair != null) {
                jong = pair.charAt(0);
                return new Result("", current());
            }
        }
        String done = current();                                             // 지금 글자 확정, 새 글자 시작
        reset();
        cho = c;
        return new Result(done, current());
    }

    private Result typeVowel(char c) {
        if (jong != 0) {
            // 받침 + 모음 → 받침이 다음 글자의 초성으로 넘어감 (각 + ㅏ = 가가, 닭 + ㅏ = 달가)
            String split = splitPair(JONG_PAIRS, jong);
            char next;
            if (split != null) {
                jong = split.charAt(0);
                next = split.charAt(1);
            } else {
                next = jong;
                jong = 0;
            }
            String done = current();
            reset();
            cho = next;
            jung = c;
            return new Result(done, current());
        }
        if (jung != 0) {
            String pair = pair(JUNG_PAIRS, jung, c);                         // 겹모음 (ㅗ+ㅏ = ㅘ ...)
            if (pair != null) {
                jung = pair.charAt(0);
                return new Result("", current());
            }
            String done = current();
            reset();
            jung = c;
            return new Result(done, current());
        }
        if (cho != 0) {
            jung = c;
            return new Result("", current());
        }
        jung = c;
        return new Result("", current());
    }

    /** 지우기: 조합 중이면 마지막 자모만 지움. 조합 중이 아니면 null (앱이 앞 글자를 지움) */
    Result backspace() {
        if (!isComposing()) return null;
        if (jong != 0) {
            String split = splitPair(JONG_PAIRS, jong);
            jong = split != null ? split.charAt(0) : 0;
        } else if (jung != 0) {
            String split = splitPair(JUNG_PAIRS, jung);
            jung = split != null ? split.charAt(0) : 0;
        } else {
            cho = 0;
        }
        return new Result("", current());
    }

    /** 지금 조합 중인 글자 */
    String current() {
        if (cho != 0 && jung != 0) {
            int code = 0xAC00 + (CHO.indexOf(cho) * 21 + JUNG.indexOf(jung)) * 28 + (jong == 0 ? 0 : JONG.indexOf(jong));
            return String.valueOf((char) code);
        }
        if (cho != 0) return String.valueOf(cho);
        if (jung != 0) return String.valueOf(jung);
        return "";
    }

    private static String pair(String[][] pairs, char a, char b) {
        for (String[] p : pairs) {
            if (p[0].charAt(0) == a && p[1].charAt(0) == b) return p[2];
        }
        return null;
    }

    /** 합친 자모 → "앞뒤" 두 글자, 합친 것이 아니면 null */
    private static String splitPair(String[][] pairs, char merged) {
        for (String[] p : pairs) {
            if (p[2].charAt(0) == merged) return p[0] + p[1];
        }
        return null;
    }
}
