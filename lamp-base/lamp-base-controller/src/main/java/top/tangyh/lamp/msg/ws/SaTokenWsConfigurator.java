package top.tangyh.lamp.msg.ws;

import cn.dev33.satoken.SaManager;
import cn.dev33.satoken.exception.SaTokenException;
import cn.dev33.satoken.session.SaSession;
import cn.dev33.satoken.stp.StpUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.websocket.HandshakeResponse;
import jakarta.websocket.server.HandshakeRequest;
import jakarta.websocket.server.ServerEndpointConfig;
import lombok.extern.slf4j.Slf4j;
import top.tangyh.basic.context.ContextConstants;

import java.util.List;
import java.util.Map;

/**
 * Authenticate WebSocket handshakes against the sa-token before any
 * @ServerEndpoint method runs.
 *
 * <p>The token is taken from (in order of precedence):
 * <ol>
 *   <li>request header named {@code SaTokenConfig.tokenName} (default {@code "satoken"})</li>
 *   <li>request header {@code Authorization}</li>
 *   <li>query string parameter {@code SaTokenConfig.tokenName} or {@code "token"}</li>
 * </ol>
 *
 * <p>If a valid token is found, the resolved {@code UserId} and {@code EmployeeId}
 * (from the sa-token JWT session claims) are written to the
 * {@link ServerEndpointConfig#getUserProperties()} map under
 * {@link #AUTH_USER_ID} and {@link #AUTH_EMPLOYEE_ID}.
 *
 * <p>If no valid token is present, no auth keys are recorded; the receiving
 * endpoint MUST close the session in that case (see {@code MsgEndpoint.onOpen}).
 *
 * @author security/lampcloud-001-anno-myMsg-ws
 * @since 2026-05-09
 */
@Slf4j
public class SaTokenWsConfigurator extends ServerEndpointConfig.Configurator {

    public static final String AUTH_EMPLOYEE_ID = "auth_employee_id";
    public static final String AUTH_USER_ID = "auth_user_id";

    @Override
    public void modifyHandshake(ServerEndpointConfig sec, HandshakeRequest request, HandshakeResponse response) {
        String tokenName = SaManager.getConfig().getTokenName();
        String token = firstHeaderValue(request.getHeaders(), tokenName);
        if (StrUtil.isBlank(token)) {
            token = firstHeaderValue(request.getHeaders(), "Authorization");
        }
        if (StrUtil.isBlank(token)) {
            Map<String, List<String>> params = request.getParameterMap();
            if (params != null) {
                List<String> qToken = params.get(tokenName);
                if (qToken == null) {
                    qToken = params.get("token");
                }
                if (qToken != null && !qToken.isEmpty()) {
                    token = qToken.get(0);
                }
            }
        }
        if (StrUtil.isBlank(token)) {
            return;
        }
        try {
            SaSession ts = StpUtil.getTokenSessionByToken(token);
            if (ts == null) {
                return;
            }
            Object loginId = ts.getLoginId();
            Object empId = ts.get(ContextConstants.JWT_KEY_EMPLOYEE_ID);
            if (loginId != null) {
                sec.getUserProperties().put(AUTH_USER_ID, String.valueOf(loginId));
            }
            if (empId != null) {
                sec.getUserProperties().put(AUTH_EMPLOYEE_ID, String.valueOf(empId));
            }
        } catch (SaTokenException e) {
            log.warn("ws handshake: invalid sa-token: {}", e.getMessage());
        }
    }

    private static String firstHeaderValue(Map<String, List<String>> headers, String name) {
        if (headers == null) {
            return null;
        }
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(name)
                    && e.getValue() != null && !e.getValue().isEmpty()) {
                return e.getValue().get(0);
            }
        }
        return null;
    }
}
