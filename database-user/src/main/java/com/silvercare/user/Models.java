package com.silvercare.user;

import java.time.LocalDate;
import java.time.LocalTime;
import jakarta.validation.constraints.*;

final class Models {
    static final String PHONE = "1[3-9][0-9]{9}";
    static final String NAME = "[\\p{IsHan}A-Za-z]{2,20}";
    record Login(@NotBlank @Size(max=32) String account, @NotBlank @Size(max=32) String password) {}
    record ProfileInput(@NotNull @Pattern(regexp=NAME) String name, @Pattern(regexp=PHONE) String phone,
                        @NotNull @PositiveOrZero Long version) {}
    record MemberInput(@NotNull @Pattern(regexp=NAME) String name, @Pattern(regexp=PHONE) String phone,
                       @NotNull @Pattern(regexp="女儿|儿子") String relation, @PositiveOrZero Long version) {}
    record Grant(@NotNull Boolean allowed, @NotNull @PositiveOrZero Long version) {}
    record Confirmation(@NotNull @Size(min=36,max=36) String token) {}
    record Profile(String name, String phone, long version) {}
    record Member(long id, String name, String relation, String phone, boolean allowed, long version) {}
    record Schedule(long id, LocalDate date, LocalTime time, boolean accompany) {}
    record Preview(String token, String recipient, String message, boolean accompany) {}
    record Pending(String owner, long member, long version, long schedule, Preview preview, long expires) {}
    static String mask(String phone) { return phone.substring(0,3) + "****" + phone.substring(7); }
}
