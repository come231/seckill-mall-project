//package com.seckill.notice.WebSocket;
//
//import com.seckill.common.exception.ServiceException;
//import lombok.extern.slf4j.Slf4j;
//import org.apache.ibatis.annotations.Param;
//import org.springframework.stereotype.Service;
//import org.springframework.web.bind.annotation.RequestParam;
//
//import javax.servlet.http.HttpServletRequest;
//import javax.websocket.*;
//import javax.websocket.server.PathParam;
//import javax.websocket.server.ServerEndpoint;
//import java.io.IOException;
//import java.util.Map;
//import java.util.concurrent.ConcurrentHashMap;
//
///**
// * @author 杨
// * @version 1.0
// * @date 2026/5/14 14:22
// * @description TODO: websocket服务
// */
//// 使用 @ServerEndpoint 注解表示此类是一个 WebSocket 端点
//// 通过(可省略) value 注解，指定 websocket 的路径
//@Slf4j
//@Service
//@ServerEndpoint("/notice/ws/{userId}")
//public class WebSocketService {
//
//    //定义map集合用于存放不同用户的会话连接
//    private static  Map<String,Session> sessions= new ConcurrentHashMap<>();
//
//    /**
//     * 用户连接时调用
//     * @param session
//     */
//    @OnOpen
//    public void onOpen(Session session,@PathParam("userId") String userId){
//        log.info("======用户连接成功========");
//        //存储会话到本地
//        sessions.put(userId, session);
//    }
//
//    /**
//     *  用户退出时调用
//     * @param session
//     */
//    @OnClose
//    public void onClose(Session session){
//        log.info("======用户{}退出========",session.getId());
//        //从本地删除会话
//        sessions.values().remove(session);
//    }
//    /**
//     * 收到客户端消息时调用
//     * @param message
//     */
//
//    @OnMessage
//    public void onMessage(String message,Session session){
//        log.info("======用户收到消息========");
//        log.info("用户消息："+message);
//    }
//
//    /**
//     * 发生错误时调用
//     */
//    @OnError
//    public void OnError(Session session){
//        log.info("======用户{}发生错误========",session.getId());
//    }
//
//    /**
//     * 发送消息
//     * @param message
//     */
//    public void sendMessage(String message, String userId){
//        log.info("======开始发送消息========");
//        log.info("发送消息："+message);
//        Session session=sessions.get(userId);
//        if(session != null && session.isOpen()){
//            try{
//                session.getBasicRemote().sendText(message);
//                log.info("发送成功");
//            } catch (IOException e) {
//                throw new ServiceException("实时发送消息失败");
//            }
//        }
//    }
//
//}
