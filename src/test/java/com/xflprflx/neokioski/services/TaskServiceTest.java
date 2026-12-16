package com.xflprflx.neokioski.services;

import com.xflprflx.neokioski.models.*;
import com.xflprflx.neokioski.models.access.AccessProfile;
import com.xflprflx.neokioski.support.TestProfiles;
import com.xflprflx.neokioski.models.template.TaskFieldDefinition;
import com.xflprflx.neokioski.models.template.TaskStepDefinition;
import com.xflprflx.neokioski.models.template.TaskTemplate;
import com.xflprflx.neokioski.models.template.TemplateStepRelation;
import com.xflprflx.neokioski.repositories.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * Testes Unitários para TaskService.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("Testes do Serviço de Tarefas (TaskService)")
class TaskServiceTest {

    @Mock private TaskRepository taskRepository;
    @Mock private TemplateStepRelationRepository stepRelationRepository;
    @Mock private ChatService chatService;
    @Mock private ChatMessageRepository chatMessageRepository;
    @Mock private TaskAlertService taskAlertService;
    @Mock private TaskTemplateRepository taskTemplateRepository;
    @Mock private TaskFieldDefinitionRepository taskFieldDefinitionRepository;
    @Mock private TaskStepDefinitionRepository taskStepDefinitionRepository;
    @Mock private TaskSlaService taskSlaService;

    private TaskService taskService;

    @BeforeEach
    void setUp() {
        taskService = new TaskService(
                taskRepository,
                stepRelationRepository,
                chatService,
                chatMessageRepository,
                taskAlertService,
                taskTemplateRepository,
                taskFieldDefinitionRepository,
                taskStepDefinitionRepository,
                taskSlaService
        );
    }

    @Test
    @DisplayName("Deve tocar em todas as coleções críticas para inicialização profunda (Deep Touch)")
    void initializeTaskData_ShouldTouchAllCriticalCollections() {
        Task task = mock(Task.class);
        TaskTemplate template = mock(TaskTemplate.class);

        when(task.getTaskTemplate()).thenReturn(template);
        when(task.getSlaResults()).thenReturn(new LinkedHashSet<>());
        when(task.getTaskEvents()).thenReturn(new LinkedHashSet<>());
        when(task.getTaskFieldValues()).thenReturn(new LinkedHashSet<>());
        when(task.getTaskStepDefinitions()).thenReturn(new LinkedHashSet<>());
        when(template.getTemplateStepRelation()).thenReturn(new LinkedHashSet<>());
        when(template.getAuthorizingUsers()).thenReturn(new LinkedHashSet<>());
        when(template.getAlertProfiles()).thenReturn(new HashSet<>());

        taskService.initializeTaskData(task);

        verify(task, atLeastOnce()).getSlaResults();
        verify(task, atLeastOnce()).getTaskEvents();
    }

    @Test
    @DisplayName("isTaskFinalized - diversos cenários")
    void isTaskFinalized_scenarios() {
        Task task = new Task();
        task.setFinalizedAt(Instant.now());
        assertTrue(taskService.isTaskFinalized(task));

        task.setFinalizedAt(null);
        assertFalse(taskService.isTaskFinalized(task));
    }

    @Test
    @DisplayName("createTask - deve criar tarefa com sucesso")
    void createTask_successfully() {
        TaskTemplate template = new TaskTemplate();
        template.setId(1L);
        User creator = new User();
        Group group = new Group();
        group.setId(1L);

        when(taskTemplateRepository.findByIdWithMetadata(1L)).thenReturn(Optional.of(template));
        when(taskRepository.save(any())).thenAnswer(i -> i.getArguments()[0]);

        Task task = taskService.createTask(template, Collections.emptyMap(), creator, group);

        assertNotNull(task);
        verify(taskRepository).save(any());
    }

    @Test
    @DisplayName("executeStep - deve executar passo e disparar notificações")
    void executeStep_successfully() {
        Long taskId = 1L;
        Task task = buildTask(null, null);
        task.setGroup(new Group());
        task.getGroup().setId(1L);
        TaskTemplate template = task.getTaskTemplate();
        template.setId(1L);
        
        TaskStepDefinition step = buildStep(2L);
        User user = buildUser(TestProfiles.admin());
        user.setUsername("testuser");

        TemplateStepRelation rel = buildRelation(step, false);
        rel.setSendNotification(true);
        rel.setNotificationMessage("Tarefa @usuario em @resposta");

        when(taskRepository.findByIdForExecution(taskId)).thenReturn(Optional.of(task));
        when(stepRelationRepository.findByTaskTemplateIdAndTaskStepDefinitionId(1L, 2L)).thenReturn(Optional.of(rel));
        when(taskRepository.save(any())).thenReturn(task);

        taskService.executeStep(taskId, step, user, "OK");

        assertEquals(step, task.getCurrentStep());
        verify(chatService).sendVolatileMessage(contains("testuser"), eq(user), any(), any(), any(), any());
    }

    @Test
    @DisplayName("findSimilarTask - deve encontrar tarefa similar")
    void findSimilarTask_found() {
        TaskTemplate template = new TaskTemplate();
        Group group = new Group();
        TaskFieldDefinition fd = new TaskFieldDefinition();
        fd.setId(1L);
        
        TaskFieldValue fv = new TaskFieldValue();
        fv.setTaskFieldDefinition(fd);
        fv.setValue("Valor1");

        Task existing = new Task();
        existing.getTaskFieldValues().add(fv);

        when(taskRepository.findByGroupAndTemplate(group, template)).thenReturn(List.of(existing));

        Optional<Task> result = taskService.findSimilarTask(template, group, Map.of(fd, "Valor1"));

        assertTrue(result.isPresent());
    }

    @Test
    @DisplayName("getAllowedNextSteps - retorna globais e entry points quando pendente")
    void getAllowedNextSteps_pendingTask() {
        TaskTemplate template = new TaskTemplate();
        TaskStepDefinition step1 = buildStep(1L);
        TemplateStepRelation rel1 = buildRelation(step1, false);
        
        TaskStepDefinition globalStep = buildStep(2L);
        TemplateStepRelation relGlobal = buildRelation(globalStep, false);
        relGlobal.setGlobal(true);

        template.getTemplateStepRelation().addAll(Set.of(rel1, relGlobal));
        Task task = buildTaskWithTemplate(template);
        task.setCurrentStep(null);

        List<TaskStepDefinition> allowed = taskService.getAllowedNextSteps(task);

        assertTrue(allowed.contains(step1));
        assertTrue(allowed.contains(globalStep));
    }

    @Test
    @DisplayName("getAllowedNextSteps - etapa de destino só aparece depois da etapa que a lista")
    void getAllowedNextSteps_targetOnlyAfterSource() {
        // Given: SEPARAR -> CONFERIR; CANCELAR solta
        TaskTemplate template = new TaskTemplate();
        TaskStepDefinition separar = buildStep(1L, "SEPARAR");
        TaskStepDefinition conferir = buildStep(2L, "CONFERIR");
        TaskStepDefinition cancelar = buildStep(3L, "CANCELAR");
        TemplateStepRelation relSeparar = buildRelation(separar, false);
        relSeparar.getAllowedNextSteps().add(conferir);
        template.getTemplateStepRelation().addAll(List.of(relSeparar, buildRelation(conferir, false), buildRelation(cancelar, false)));
        Task task = buildTaskWithTemplate(template);

        // When / Then: na abertura não aparece; depois de SEPARAR, só ela
        assertEquals(List.of(separar, cancelar), taskService.getAllowedNextSteps(task));
        task.setCurrentStep(separar);
        assertEquals(List.of(conferir), taskService.getAllowedNextSteps(task));
    }

    @Test
    @DisplayName("getAllowedNextSteps - etapa listada por uma etapa global só aparece depois dela")
    void getAllowedNextSteps_targetOfGlobalOnlyAfterGlobal() {
        // Given: SEPARAR e CANCELAR comuns; PAUSAR global -> RETOMAR
        TaskTemplate template = new TaskTemplate();
        TaskStepDefinition separar = buildStep(1L, "SEPARAR");
        TaskStepDefinition cancelar = buildStep(2L, "CANCELAR");
        TaskStepDefinition pausar = buildStep(3L, "PAUSAR");
        TaskStepDefinition retomar = buildStep(4L, "RETOMAR");
        TemplateStepRelation relPausar = buildRelation(pausar, false);
        relPausar.setGlobal(true);
        relPausar.getAllowedNextSteps().add(retomar);
        template.getTemplateStepRelation().addAll(List.of(buildRelation(separar, false), buildRelation(cancelar, false),
                relPausar, buildRelation(retomar, false)));
        Task task = buildTaskWithTemplate(template);

        // When / Then: na abertura e depois de SEPARAR (sem próximas), RETOMAR não aparece
        assertEquals(List.of(separar, cancelar, pausar), taskService.getAllowedNextSteps(task));
        task.setCurrentStep(separar);
        assertEquals(List.of(cancelar, pausar), taskService.getAllowedNextSteps(task));
        // Depois de PAUSAR: só RETOMAR
        task.setCurrentStep(pausar);
        assertEquals(List.of(retomar), taskService.getAllowedNextSteps(task));
    }

    @Test
    @DisplayName("getAllowedNextSteps - tarefa parada numa etapa excluída e recriada com o mesmo nome segue o fluxo dela")
    void getAllowedNextSteps_recreatedCurrentStepFoundByLabel() {
        // Given: a tarefa está em CONFERIR (id 2, antiga); o template tem CONFERIR recriada (id 5) -> ENTREGUE
        TaskTemplate template = new TaskTemplate();
        TaskStepDefinition oldConferir = buildStep(2L, "CONFERIR");
        TaskStepDefinition newConferir = buildStep(5L, "CONFERIR");
        TaskStepDefinition entregue = buildStep(4L, "ENTREGUE");
        TemplateStepRelation relConferir = buildRelation(newConferir, false);
        relConferir.getAllowedNextSteps().add(entregue);
        template.getTemplateStepRelation().addAll(List.of(relConferir, buildRelation(entregue, true)));
        Task task = buildTaskWithTemplate(template);
        task.setCurrentStep(oldConferir);

        // When
        List<TaskStepDefinition> allowed = taskService.getAllowedNextSteps(task);

        // Then: antes ficava vazia (só globais); agora oferece ENTREGUE
        assertEquals(List.of(entregue), allowed);
    }

    @Test
    @DisplayName("getAllowedNextSteps - etapa recriada sem próximas definidas não oferece ela mesma")
    void getAllowedNextSteps_recreatedCurrentStepNotOfferedAgain() {
        // Given: tarefa em A (id 1, antiga); template com A recriada (id 7, sem próximas) e B
        TaskTemplate template = new TaskTemplate();
        TaskStepDefinition oldA = buildStep(1L, "A");
        TaskStepDefinition newA = buildStep(7L, "A");
        TaskStepDefinition b = buildStep(2L, "B");
        template.getTemplateStepRelation().addAll(List.of(buildRelation(newA, false), buildRelation(b, false)));
        Task task = buildTaskWithTemplate(template);
        task.setCurrentStep(oldA);

        // When / Then
        assertEquals(List.of(b), taskService.getAllowedNextSteps(task));
    }

    @Test
    @DisplayName("broadcast - deve notificar ouvintes")
    void broadcast_notifiesListeners() {
        Task task = new Task();
        List<Task> received = new ArrayList<>();
        taskService.register(1L, received::add);
        taskService.broadcast(1L, task);
        assertEquals(1, received.size());
    }

    // =====================================================================
    // Auxiliares de fábrica
    // =====================================================================

    private Task buildTask(Instant finalizedAt, TaskStepDefinition currentStep) {
        Task task = new Task();
        task.setId(1L);
        task.setFinalizedAt(finalizedAt);
        task.setCurrentStep(currentStep);
        task.setTaskEvents(new LinkedHashSet<>());
        TaskTemplate template = new TaskTemplate();
        task.setTaskTemplate(template);
        return task;
    }

    private Task buildTaskWithTemplate(TaskTemplate template) {
        Task task = new Task();
        task.setId(1L);
        task.setTaskTemplate(template);
        return task;
    }

    private TaskStepDefinition buildStep(Long id) {
        TaskStepDefinition step = new TaskStepDefinition();
        step.setId(id);
        step.setLabel("Step " + id);
        return step;
    }

    private TaskStepDefinition buildStep(Long id, String label) {
        TaskStepDefinition step = buildStep(id);
        step.setLabel(label);
        return step;
    }

    private TemplateStepRelation buildRelation(TaskStepDefinition step, boolean isFinalizer) {
        TemplateStepRelation rel = new TemplateStepRelation();
        rel.setTaskStepDefinition(step);
        rel.setFinalizer(isFinalizer);
        return rel;
    }

    private User buildUser(AccessProfile profile) {
        User user = new User();
        user.setProfile(profile);
        return user;
    }
}