package kiosk;

import java.util.*;
import java.util.stream.Collectors;

/** JSON 문자열 작성과 입력값 검사를 돕는다. 응답에는 공개할 항목만 직접 골라 담고 금액은 정수 원 단위로 쓴다. */
final class Json {
    /**
     * 문자열을 JSON 문자열로 바꾼다. 따옴표와 역슬래시를 처리하고 제어 문자는 공백으로 바꾼다.
     *
     * @param text 원본 문자열
     * @return 따옴표로 감싼 문자열. 원본이 null이면 따옴표 없는 문자열 null
     */
    static String q(String text) {
        if (text == null) return "null";
        return "\"" + text.replace("\\","\\\\").replace("\"","\\\"")
                .replaceAll("\\p{Cntrl}", " ") + "\"";
    }
    /**
     * 문자열 목록을 JSON 배열로 바꾼다.
     *
     * @param values 문자열 목록
     * @return JSON 배열
     */
    static String strings(Collection<String> values) {
        return values.stream().map(Json::q).collect(Collectors.joining(",", "[", "]"));
    }
    /**
     * 조건이 거짓이면 요청 처리를 멈춘다. 서버는 이 예외를 400 응답으로 바꾼다.
     *
     * @param valid 만족해야 하는 조건
     * @throws IllegalArgumentException 조건이 거짓인 경우
     */
    static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException();
    }
}
