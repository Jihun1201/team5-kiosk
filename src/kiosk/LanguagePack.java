package kiosk;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * 손님 화면의 표시 문구와 발화 언어를 제공한다. 주문과 DB 값은 변경하지 않는다. 요구사항 SYS01-001에 해당한다.
 *
 * @param language 언어 코드
 * @param speech 음성 합성에 쓰는 언어 태그
 * @param words 한국어 원문과 번역의 짝
 */
public record LanguagePack(String language, String speech, Map<String,String> words) {
    /**
     * 한국어 원문과 영어 번역을 서버 시작 시 한 번 읽는다.
     *
     * @return 영어 언어팩
     * @throws IOException 파일을 읽지 못하거나 번역 형식이 잘못된 경우
     */
    public static LanguagePack load() throws IOException {
        var words=new LinkedHashMap<String,String>();
        for (String line:Files.readAllLines(Path.of("web","english.txt"))) {
            if(line.isBlank() || line.startsWith("#")) continue;
            var pair=line.split("[|]",-1);
            if(pair.length!=2 || pair[0].isBlank() || pair[1].isBlank()
                    || words.putIfAbsent(pair[0],pair[1])!=null)
                throw new IOException("Invalid translation: "+line);
        }
        return new LanguagePack("en","en-US",Map.copyOf(words));
    }

    /**
     * 키오스크의 기본 언어는 한국어이며 한국어 화면은 원문을 사용한다.
     *
     * @param code 언어 코드(ko 또는 en)
     * @return 선택한 언어팩
     * @throws IllegalArgumentException 지원하지 않는 언어인 경우
     */
    public LanguagePack select(String code) {
        return switch(code) {
            case "ko" -> new LanguagePack("ko","ko-KR",Map.of());
            case "en" -> this;
            default -> throw new IllegalArgumentException();
        };
    }

    /**
     * 번역표가 없는 점주 입력은 원문을 보존한다.
     *
     * @param source 한국어 원문
     * @return 번역. 없으면 원문
     */
    public String text(String source) { return words.getOrDefault(source,source); }

    /**
     * 손님 화면에 보낼 언어팩을 만든다.
     *
     * @return 언어 코드와 음성 태그 및 번역을 담은 JSON
     */
    public String json() {
        var content=new StringJoiner(",","{","}");
        words.forEach((key,value)->content.add(Json.q(key)+":"+Json.q(value)));
        return "{\"language\":"+Json.q(language)+",\"speech\":"+Json.q(speech)+",\"words\":"+content+"}";
    }
}
