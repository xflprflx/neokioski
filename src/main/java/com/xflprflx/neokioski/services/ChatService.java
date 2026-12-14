package com.xflprflx.neokioski.services;

import org.springframework.security.access.prepost.PreAuthorize;
import com.xflprflx.neokioski.models.ChatMessage;
import com.xflprflx.neokioski.models.Group;
import com.xflprflx.neokioski.models.MessageReaction;
import com.xflprflx.neokioski.models.MessageEdit;
import com.xflprflx.neokioski.models.Task;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.repositories.ChatMessageRepository;
import com.xflprflx.neokioski.repositories.MessageReactionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Service
/**
 * Serviço responsável por gerenciar a lógica de negócios relacionada às mensagens de chat (envio, edição, exclusão e reações).
 */
public class ChatService {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ChatService.class);


    private final ChatMessageRepository repository;
    private final MessageReactionRepository reactionRepository;
    private final TaskService taskService;
    private final Map<Long, List<Consumer<ChatMessage>>> listeners = Collections.synchronizedMap(new HashMap<>());
 
    private com.xflprflx.neokioski.services.AccessService accessService;

    /** Injeção opcional: sem o serviço de acesso, a moderação cai para o super administrador. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAccessService(com.xflprflx.neokioski.services.AccessService accessService) {
        this.accessService = accessService;
    }

    private boolean canModerate(User user) {
        if (user == null) return false;
        if (accessService != null) {
            return accessService.canWrite(user, com.xflprflx.neokioski.models.enums.AccessResource.CHAT_MODERATION);
        }
        return user.isSuperAdmin();
    }

    public ChatService(ChatMessageRepository repository, 
                       MessageReactionRepository reactionRepository, 
                       @org.springframework.context.annotation.Lazy TaskService taskService) {
        this.repository = repository;
        this.reactionRepository = reactionRepository;
        this.taskService = taskService;
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('CHAT')")
    public ChatMessage sendMessage(String content, User user, Group group) {
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return sendMessage(content, user, group, null, null, null);
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('CHAT')")
    public ChatMessage sendMessage(String content, User user, Group group, ChatMessage replyTo, String alertSound, String alertRoles) {
        ChatMessage message = new ChatMessage(content, user, group, replyTo);
        message.setAlertSound(alertSound);
        message.setAlertRoles(alertRoles);
        message = repository.save(message);
        broadcast(group.getId(), message);
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return message;
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public ChatMessage sendVolatileMessage(String content, User user, Group group, ChatMessage replyTo, String alertSound, String alertRoles) {
        // Mensagem VOLÁTIL: Não salvamos no banco
        ChatMessage message = new ChatMessage(content, user, group, replyTo);
        message.setAlertSound(alertSound);
        message.setAlertRoles(alertRoles);
        
        // Atribuir ID temporário negativo para que a UI aceite como mensagem válida mas temporária
        message.setId(-1L * System.currentTimeMillis());
        
        broadcast(group.getId(), message);
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return message;
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('TASKS')")
    public ChatMessage sendMessageWithTask(String content, User user, Group group, Task task, String alertSound, String alertRoles) {
        ChatMessage message = new ChatMessage(content, user, group, null);
        message.setAlertSound(alertSound);
        message.setAlertRoles(alertRoles);
        message.setTask(task);
        message = repository.save(message);
        broadcast(group.getId(), message);
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return message;
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public ChatMessage sendSystemAlertForTask(String content, Task task) {
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return sendSystemAlertForTask(content, task, null, null);
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public ChatMessage sendSystemAlertForTask(String content, Task task, String alertSound, String alertRoles) {
        // Alerta VOLÁTIL: Não salvamos no banco para economizar espaço
        String finalContent = (content == null || content.isBlank()) ? "Alerta de tempo esgotado" : content;
        
        ChatMessage alertMsg = new ChatMessage(finalContent, null, task.getGroup(), null);
        alertMsg.setAlertSound(alertSound);
        alertMsg.setAlertRoles(alertRoles);
        
        // Atribuir ID negativo para que a UI aceite como mensagem válida mas temporária
        alertMsg.setId(-1L * System.currentTimeMillis());
        
        // Responder à primeira mensagem da tarefa (geralmente o card original)
        List<ChatMessage> msgs = repository.findByTaskOrderByIdAsc(task);
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (!msgs.isEmpty()) {
            alertMsg.setReplyTo(msgs.get(0));
        }

        broadcast(task.getGroup().getId(), alertMsg);

        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return alertMsg;
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void broadcastSoundOnly(String alertSound, String alertRoles, Group group) {
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (alertSound == null || alertSound.isEmpty()) return;
        
        ChatMessage ephemeral = new ChatMessage("(Alerta Sonoro)", null, group, null);
        ephemeral.setAlertSound(alertSound);
        ephemeral.setAlertRoles(alertRoles);
        broadcast(group.getId(), ephemeral);
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public ChatMessage linkTaskToMessage(Long messageId, Task task) {
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return repository.findById(messageId).map(msg -> {
            msg.setTask(task);
            taskService.initializeTaskData(task);
            ChatMessage saved = repository.save(msg);
            broadcast(saved.getGroup().getId(), saved);
            /*
             * Retorna o resultado final processado pelo métodx.
             */
            return saved;
        }).orElse(null);
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> getMessagesByGroup(Group group, java.time.Instant start, java.time.Instant end) {
        List<ChatMessage> messages = repository.findByGroupAndTimestampBetweenOrderByTimestampAsc(group, start, end);
        
        // #improve_n+1 - Graças ao @BatchSize nas entidades, este laço disparará apenas 
        // uma query por tipo de coleção para o lote todo, garantindo performance e evitando LazyInitializationException.
        messages.forEach(m -> {
            if (m.getTask() != null) {
                taskService.initializeTaskData(m.getTask());
            }
        });
        
        return messages;
    }

    @Transactional(readOnly = true)
    public List<ChatMessage> getMessagesByGroup(Group group) {
        List<ChatMessage> messages = repository.findByGroupOrderByTimestampAsc(group);
        
        messages.forEach(m -> {
            if (m.getTask() != null) {
                taskService.initializeTaskData(m.getTask());
            }
        });
        
        return messages;
    }

    @Transactional(readOnly = true)
    public java.util.Optional<ChatMessage> getMessageById(Long id) {
        java.util.Optional<ChatMessage> msgOpt = repository.findByIdWithFullGraph(id);
        msgOpt.ifPresent(m -> {
            if (m.getTask() != null) {
                taskService.initializeTaskData(m.getTask());
            }
        });
        return msgOpt;
    }


    @Transactional(readOnly = true)
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public List<ChatMessage> searchMessages(Group group, String query, int page, int size) {
        List<ChatMessage> results = repository.searchMessages(group, query, org.springframework.data.domain.PageRequest.of(page, size));
        
        // #improve_n+1 - Inicializar profundamente os dados da tarefa para o preview na UI
        results.forEach(m -> {
            if (m.getTask() != null) {
                taskService.initializeTaskData(m.getTask());
            }
        });
        
        /*
         * Retorna o resultado final processado pelo métodx.
         */
        return results;
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('CHAT')")
    public void toggleReaction(Long messageId, User user, String emoji) {
        repository.findByIdWithFullGraph(messageId).ifPresent(message -> {
            reactionRepository.findByChatMessageAndUserAndEmoji(message, user, emoji)
                    .ifPresentOrElse(
                            reaction -> {
                                message.getReactions().remove(reaction);
                                reactionRepository.delete(reaction);
                            },
                            () -> {
                                MessageReaction reaction = new MessageReaction(emoji, user, message);
                                message.getReactions().add(reaction);
                                reactionRepository.save(reaction);
                            }
                    );
            broadcast(message.getGroup().getId(), message);
        });
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('CHAT')")
    public void editMessage(Long messageId, String newContent, User user) {
        repository.findByIdWithFullGraph(messageId).ifPresent(message -> {
            // Apenas o autor pode editar (ou sistema se necessário, mas aqui assumimos autor)
            /*
             * Avalia uma condição (if) para desvio de fluxo da lógica principal.
             */
            if (message.getUser().equals(user) && !message.isDeleted()) {
                MessageEdit edit = new MessageEdit(message.getContent(), message);
                message.getEdits().add(edit);
                message.setContent(newContent);
                repository.save(message);
                broadcast(message.getGroup().getId(), message);
            }
        });
    }

    @Transactional
    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    @PreAuthorize("@accessService.canWrite('CHAT')")
    public void deleteMessage(Long messageId, User user) {
        repository.findByIdWithFullGraph(messageId).ifPresent(message -> {
            // Apenas o autor ou ADMIN (opcional, mas foco no autor por enquanto) pode excluir
            boolean isAdmin = canModerate(user);
            /*
             * Avalia uma condição (if) para desvio de fluxo da lógica principal.
             */
            if ((message.getUser().equals(user) || isAdmin) && !message.isDeleted()) {
                message.setDeleted(true);
                repository.save(message);
                broadcast(message.getGroup().getId(), message);
            }
        });
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void register(Long groupId, Consumer<ChatMessage> listener) {
        listeners.computeIfAbsent(groupId, k -> new CopyOnWriteArrayList<>()).add(listener);
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    public void unregister(Long groupId, Consumer<ChatMessage> listener) {
        List<Consumer<ChatMessage>> groupListeners = listeners.get(groupId);
        /*
         * Avalia uma condição (if) para desvio de fluxo da lógica principal.
         */
        if (groupListeners != null) {
            groupListeners.remove(listener);
        }
    }

    /**
     * métodx ou construtor que encapsula parte da lógica de negócio e regras do serviço.
     */
    private void broadcast(Long groupId, ChatMessage message) {
        // Inicializar a tarefa enquanto a transação ainda está ativa (se houver uma)
        if (message.getTask() != null) {
            try {
                taskService.initializeTaskData(message.getTask());
            } catch (Exception e) {
                // Se falhar (ex: fora de transação), o objeto pode já estar inicializado pelo caller
            }
        }

        // Capturar a referência final para uso no lambda
        final ChatMessage readyMessage = message;

        Runnable doBroadcast = () -> {
            List<Consumer<ChatMessage>> groupListeners = listeners.get(groupId);
            if (groupListeners != null) {
                for (Consumer<ChatMessage> listener : groupListeners) {
                    try {
                        listener.accept(readyMessage);
                    } catch (Exception e) {
                        log.error("Erro ao notificar listener de Chat no grupo {}", groupId, e);
                    }
                }
            }
        };

        if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    doBroadcast.run();
                }
            });
        } else {
            doBroadcast.run();
        }
    }
}
