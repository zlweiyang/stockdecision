package com.stockdecision.service;

import com.stockdecision.model.Message;
import com.stockdecision.model.Session;
import com.stockdecision.repository.ChatRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class SessionService {

    private final ChatRepository repository;

    public SessionService(ChatRepository repository) {
        this.repository = repository;
    }

    public List<Session> getAllSessions() {
        return repository.getAllSessions();
    }

    public Session getSession(String id) {
        return repository.getSession(id);
    }

    public Session createSession(Session session) {
        return repository.createSession(session);
    }

    public Session updateSession(String id, Session updates) {
        Session session = repository.updateSession(id, updates);
        if (session == null) {
            throw new RuntimeException("会话不存在: " + id);
        }
        return session;
    }

    public void deleteSession(String id) {
        repository.deleteSession(id);
    }

    public List<Message> getMessagesBySession(String sessionId) {
        return repository.getMessagesBySession(sessionId);
    }

    public Message createMessage(Message message) {
        return repository.createMessage(message);
    }

    public void updateMessage(String id, Message updates) {
        repository.updateMessage(id, updates);
    }
}
