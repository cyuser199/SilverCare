package com.silvercare.coordination;

import static com.silvercare.coordination.CoordinationModels.Family;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class UserFamilyClient {
    static final String SESSION_COOKIE = "SCUSERSESSION";
    private final RestClient client;

    UserFamilyClient(@Value("${coordination.user-base-url}") String baseUrl) {
        var requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build());
        requestFactory.setReadTimeout(Duration.ofSeconds(2));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    Optional<Authorization> authorized(long familyId, String userSession) {
        if (userSession == null || !userSession.matches("[A-Za-z0-9._-]{1,256}")) {
            return Optional.empty();
        }
        try {
            Member member = client.get().uri("/api/v1/family/{id}", familyId)
                    .header(HttpHeaders.COOKIE, SESSION_COOKIE + "=" + userSession)
                    .retrieve().body(Member.class);
            if (member == null || member.id() == null || member.id() != familyId
                    || member.version() == null || member.version() < 0 || !member.allowed()
                    || member.name() == null || member.relation() == null
                    || member.phone() == null || !member.phone().matches("[0-9]{3}\\*{4}[0-9]{4}")) {
                return Optional.empty();
            }
            return Optional.of(new Authorization(member.version(),
                    new Family(member.relation(), member.name(), member.phone())));
        } catch (RestClientException ex) {
            // A failed authorization lookup never permits a send.
            return Optional.empty();
        }
    }

    record Authorization(long version, Family family) {}
    private record Member(Long id, String name, String relation, String phone, boolean allowed, Long version) {}
}
