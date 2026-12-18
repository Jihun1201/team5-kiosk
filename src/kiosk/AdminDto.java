package kiosk;

/** 점주 식별자와 salt를 포함한 비밀번호 해시. 화면에 전달하지 않는다. */
public record AdminDto(String adminId, String passwordHash) {}
