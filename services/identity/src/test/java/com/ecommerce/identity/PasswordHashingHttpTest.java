package com.ecommerce.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class PasswordHashingHttpTest extends HttpTestBase {

    @Autowired
    PasswordHasher passwords;

    @Test
    void bcryptNeverRunsInsideATransaction() throws Exception {
        List<Boolean> insideTransaction = new CopyOnWriteArrayList<>();
        Answer<Object> spy = invocation -> {
            insideTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return invocation.callRealMethod();
        };
        doAnswer(spy).when(encoder).matches(anyString(), anyString());
        doAnswer(spy).when(encoder).encode(any());

        assertEquals(201, send("POST", "/api/v1/auth/register",
                "{\"name\":\"Maria Silva\",\"email\":\"m@example.com\",\"password\":\"Senha@123\"}").statusCode());
        assertEquals(401, login("absent@example.com", PASSWORD).statusCode());
        String token = session(login("m@example.com", PASSWORD)).accessToken();
        assertEquals(204, send("PUT", "/api/v1/users/me/password", passwordChange(PASSWORD, NEW_PASSWORD),
                "Authorization", bearer(token)).statusCode());

        assertEquals(List.of(false, false, false, false, false), insideTransaction);
    }

    @Test
    void answersLoginBusyWhenNoPermitFreesUp() throws Exception {
        Account account = insertUser();
        List<PasswordHasher.Permit> held = new ArrayList<>();
        try {
            for (int i = 0; i < 16; i++) {
                held.add(passwords.acquire());
            }
            var response = login(account.email(), PASSWORD);
            assertEquals(503, response.statusCode());
            assertEquals("LOGIN_BUSY", code(response));
            assertEquals("2", response.headers().firstValue("Retry-After").orElseThrow());
        } finally {
            held.forEach(PasswordHasher.Permit::close);
        }
        assertEquals(200, login(account.email(), PASSWORD).statusCode());
    }
}
