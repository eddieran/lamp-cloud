package top.tangyh.lamp.msg.ws;

import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import jakarta.websocket.CloseReason;
import jakarta.websocket.OnClose;
import jakarta.websocket.OnError;
import jakarta.websocket.OnMessage;
import jakarta.websocket.OnOpen;
import jakarta.websocket.Session;
import jakarta.websocket.server.PathParam;
import jakarta.websocket.server.ServerEndpoint;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import top.tangyh.basic.base.request.PageParams;
import top.tangyh.basic.context.ContextUtil;
import top.tangyh.basic.database.mybatis.conditions.Wraps;
import top.tangyh.basic.jackson.JsonUtil;
import top.tangyh.basic.utils.BeanPlusUtil;
import top.tangyh.basic.utils.SpringUtils;
import top.tangyh.basic.utils.StrPool;
import top.tangyh.lamp.msg.entity.ExtendNotice;
import top.tangyh.lamp.msg.enumeration.NoticeRemindModeEnum;
import top.tangyh.lamp.msg.service.ExtendNoticeService;
import top.tangyh.lamp.msg.vo.MyMsgResult;
import top.tangyh.lamp.msg.vo.result.ExtendNoticeResultVO;

import java.io.IOException;
import java.util.Map;

/**
 * @author zuihou
 * @date 2021/8/4 23:47
 */
@ServerEndpoint(value = "/anno/myMsg/{principal}", configurator = SaTokenWsConfigurator.class)
@Component
@Slf4j
public class MsgEndpoint {

    /**
     * Resolve the authenticated employeeId stamped on the WebSocket session by
     * {@link SaTokenWsConfigurator#modifyHandshake}. Returns {@code null} if no
     * sa-token was presented at handshake time, or if the URL {@code {principal}}
     * does not match the authenticated employeeId.
     */
    private static String authenticatedEmployeeId(Session session, String pathPrincipal) {
        Object obj = session.getUserProperties().get(SaTokenWsConfigurator.AUTH_EMPLOYEE_ID);
        if (!(obj instanceof String authEmpId) || StrUtil.isBlank(authEmpId)) {
            return null;
        }
        if (StrUtil.isNotBlank(pathPrincipal) && !StrUtil.equals(pathPrincipal, authEmpId)) {
            return null;
        }
        return authEmpId;
    }

    /**
     * 连接成功
     *
     * @param session
     */
    @OnOpen
    public void onOpen(@PathParam("principal") String principal, Session session) {
        String employeeId = authenticatedEmployeeId(session, principal);
        if (employeeId == null) {
            log.warn("ws auth-failure: principal={}, sessionId={}", principal, session.getId());
            try {
                session.close(new CloseReason(CloseReason.CloseCodes.VIOLATED_POLICY, "auth"));
            } catch (IOException ignore) {
                // best-effort
            }
            return;
        }
        log.info("连接成功");
        WebSocketObserver observer = new WebSocketObserver(session);
        // get subject
        WebSocketSubject subject = WebSocketSubject.Holder.getSubject(employeeId);
        // register observer into subject
        subject.addObserver(observer);
    }

    /**
     * 连接关闭
     *
     * @param session
     */
    @OnClose
    public void onClose(@PathParam("principal") String principal, Session session) {
        String employeeId = authenticatedEmployeeId(session, principal);
        if (employeeId == null) {
            return;
        }
        log.info("连接关闭");
        // get subject
        WebSocketSubject subject = WebSocketSubject.Holder.getSubject(employeeId);

        // get observer
        WebSocketObserver observer = new WebSocketObserver(session);
        // delete observer from subject
        subject.deleteObserver(observer);

        // close session and close Web Socket connection
        try {
            if (session.isOpen()) {
                session.close();
            }
        } catch (IOException e) {
            throw new RuntimeException("close web socket session error.", e);
        }
    }

    /**
     * 接收客户端发送的消息， 并返回数据给客户端
     *
     * @param text
     */
    @OnMessage
    public String onMsg(@PathParam("principal") String principal, Session session, String text) {
        if (StrUtil.isEmpty(text) || "ping".equals(text)) {
            return StrPool.EMPTY;
        }
        // The handshake configurator already validates the sa-token; here we
        // re-derive the authenticated employeeId from the session's user
        // properties rather than trusting the URL parameter directly. If the
        // URL {principal} does not match the authenticated employeeId, the
        // request is dropped.
        String employeeId = authenticatedEmployeeId(session, principal);
        if (employeeId == null) {
            return StrPool.EMPTY;
        }
        log.info("employeeId={}, text={}", employeeId, text);
        ContextUtil.setEmployeeId(employeeId);

        PageParams<ExtendNotice> params = new PageParams<>(1, 10);
        ExtendNoticeService superService = SpringUtils.getBean(ExtendNoticeService.class);

        IPage<ExtendNotice> todoList = params.buildPage(ExtendNotice.class);
        IPage<ExtendNotice> noticeList = params.buildPage(ExtendNotice.class);
        IPage<ExtendNotice> earlyWarningList = params.buildPage(ExtendNotice.class);
        superService.page(todoList, Wraps.<ExtendNotice>lbQ()
                .eq(ExtendNotice::getRemindMode, NoticeRemindModeEnum.TO_DO.getValue()).
                eq(ExtendNotice::getIsRead, false).eq(ExtendNotice::getRecipientId, ContextUtil.getEmployeeId()));
        superService.page(noticeList, Wraps.<ExtendNotice>lbQ()
                .eq(ExtendNotice::getRemindMode, NoticeRemindModeEnum.NOTICE.getValue()).
                eq(ExtendNotice::getIsRead, false).eq(ExtendNotice::getRecipientId, ContextUtil.getEmployeeId()));
        superService.page(earlyWarningList, Wraps.<ExtendNotice>lbQ()
                .eq(ExtendNotice::getRemindMode, NoticeRemindModeEnum.EARLY_WARNING.getValue()).
                eq(ExtendNotice::getIsRead, false).eq(ExtendNotice::getRecipientId, ContextUtil.getEmployeeId()));

        MyMsgResult result = MyMsgResult.builder()
                .todoList(BeanPlusUtil.toBeanPage(todoList, ExtendNoticeResultVO.class))
                .noticeList(BeanPlusUtil.toBeanPage(noticeList, ExtendNoticeResultVO.class))
                .earlyWarningList(BeanPlusUtil.toBeanPage(earlyWarningList, ExtendNoticeResultVO.class))
                .build();

        Map<String, Object> map = MapUtil.newHashMap();
        map.put("type", "2");
        map.put("data", result);
        return JsonUtil.toJson(map);
    }

    @OnError
    public void onError(Session session, Throwable error) {
        log.info("连接error");
        throw new RuntimeException("web socket error.", error);
    }
}
