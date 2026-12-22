package com.quantlime.telegramfeed.domain;

import static lombok.AccessLevel.PRIVATE;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.NoArgsConstructor;

/** 텔레그램 글 본문에서 링크를 다루는 규칙 - 글자 수 필터와 제목 붙이기가 같은 기준을 쓰게 한곳에 둔다. */
@NoArgsConstructor(access = PRIVATE)
public final class PostLinks {

    private static final Pattern URL = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);

    public static String removeFrom(String content) {
        return URL.matcher(content).replaceAll("").trim();
    }

    public static Optional<String> findFirst(String content) {
        Matcher matcher = URL.matcher(content);
        return matcher.find() ? Optional.of(matcher.group()) : Optional.empty();
    }
}
