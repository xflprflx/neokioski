package com.xflprflx.neokioski.repositories;

import com.xflprflx.neokioski.models.Group;
import com.xflprflx.neokioski.models.Task;
import com.xflprflx.neokioski.models.User;
import com.xflprflx.neokioski.models.template.TaskTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * Repositório de acesso a dados para gerenciamento principal da entidade de tarefas (Task).
 */
public interface TaskRepository extends JpaRepository<Task, Long>, JpaSpecificationExecutor<Task> {
    
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("SELECT t FROM Task t WHERE t.id = :id")
    java.util.Optional<Task> findByIdWithCollections(@Param("id") Long id);

    /**
     * Trava a linha da tarefa (SELECT ... FOR UPDATE) até o fim da transação. Usado no apontamento de etapas para que
     * dois cliques simultâneos na mesma tarefa sejam processados um de cada vez: o segundo só lê a tarefa depois que o
     * primeiro gravou, e então é recusado pela validação de estado.
     * @param id Id da tarefa.
     * @return O próprio id, se a tarefa existir.
     */
    @Query(value = "SELECT id FROM tb_tasks WHERE id = :id FOR UPDATE", nativeQuery = true)
    java.util.Optional<Long> lockForExecution(@Param("id") Long id);

    // Query otimizada para executeStep: carrega task + TODAS as coleções numa única ida ao banco
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {
        "taskTemplate", "creator", "group", "currentStep",
        "taskEvents", "taskEvents.user", "taskEvents.taskStepDefinition",
        "taskStepDefinitions",
        "taskFieldValues", "taskFieldValues.taskFieldDefinition",
        "slaResults", "slaResults.slaConfig",
        "triggeredAlertIds"
    }, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("SELECT t FROM Task t WHERE t.id = :id")
    java.util.Optional<Task> findByIdForExecution(@Param("id") Long id);

    // #improve_n+1
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("SELECT DISTINCT t FROM Task t WHERE t.group = :group ORDER BY t.createdAt DESC")
     /**
     * Busca todas as tarefas associadas a um grupo específico, carregando suas coleções relacionadas.
     * @param group O grupo associado.
     * @return Lista de tarefas pertencentes ao grupo.
     */
    List<Task> findByGroupWithCollections(@Param("group") Group group);

    // #improve_n+1
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("SELECT DISTINCT t FROM Task t LEFT JOIN t.taskEvents e WHERE t.group = :group AND (t.creator = :user OR e.user = :user) ORDER BY t.createdAt DESC")
 /**
     * Retorna tarefas do grupo em que o usuário participou como criador ou agindo em algum evento.
     * @param group O grupo de tarefas.
     * @param user O usuário a ser filtrado.
     * @return Lista ordenada decrescente por data de criação.
     */
    List<Task> findMyTasksByGroup(@Param("group") Group group, @Param("user") User user);

    // #improve_n+1
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("""
           SELECT t FROM Task t
           LEFT JOIN TemplateStepRelation sr
             ON sr.taskTemplate = t.taskTemplate
            AND sr.taskStepDefinition = t.currentStep
           WHERE (t.currentStep IS NULL OR sr IS NULL OR sr.isFinalizer = false)
           """)
 /**
     * Consulta todas as tarefas pendentes, isto é, que não estão em um passo considerado "finalizador".
     * @return Lista de todas as tarefas globais pendentes.
     */
    List<Task> findAllPending();
    
    @Query("""
           SELECT COUNT(t) FROM Task t
           LEFT JOIN TemplateStepRelation sr
             ON sr.taskTemplate = t.taskTemplate
            AND sr.taskStepDefinition = t.currentStep
           WHERE (t.currentStep IS NULL OR sr IS NULL OR sr.isFinalizer = false)
           """)
    long countAllPending();

    // #improve_n+1
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("""
           SELECT DISTINCT t FROM Task t
           LEFT JOIN TemplateStepRelation sr
             ON sr.taskTemplate = t.taskTemplate
            AND sr.taskStepDefinition = t.currentStep
           WHERE t.group = :group
             AND (t.currentStep IS NULL OR sr IS NULL OR sr.isFinalizer = false)
           ORDER BY t.createdAt DESC
           """)
    List<Task> findPendingByGroup(@Param("group") Group group);

    @Query("""
           SELECT COUNT(t) FROM Task t
           LEFT JOIN TemplateStepRelation sr
             ON sr.taskTemplate = t.taskTemplate
            AND sr.taskStepDefinition = t.currentStep
           WHERE t.group = :group
             AND (t.currentStep IS NULL OR sr IS NULL OR sr.isFinalizer = false)
           """)
    long countPendingByGroup(@Param("group") Group group);

    @Query("""
           SELECT COUNT(t) FROM Task t
           LEFT JOIN TemplateStepRelation sr
             ON sr.taskTemplate = t.taskTemplate
            AND sr.taskStepDefinition = t.currentStep
           WHERE t.group IN :groups
             AND (t.currentStep IS NULL OR sr IS NULL OR sr.isFinalizer = false)
           """)
    long countPendingByGroups(@Param("groups") List<Group> groups);

    // #improve_n+1 - EntityGraph no Dashboard focado em ManyToOne. Coleções (taskEvents, slaResults) são carregadas via SUBSELECT configurado nas entidades.
    // #improve_n+1 - EntityGraph no Dashboard focado em ManyToOne e principais ToMany via SUBSELECT
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {
            "taskTemplate", "creator", "group", "currentStep", 
            "taskFieldValues", "taskFieldValues.taskFieldDefinition",
            "slaResults", "slaResults.slaConfig",
            "taskEvents", "taskEvents.user", "taskEvents.taskStepDefinition"
    }, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    @Query("SELECT DISTINCT t FROM Task t WHERE t.group = :group AND t.createdAt BETWEEN :start AND :end ORDER BY t.createdAt DESC")
    List<Task> findByGroupAndCreatedAtBetweenOrderByCreatedAtDesc(@Param("group") Group group, @Param("start") java.time.Instant start, @Param("end") java.time.Instant end);

    // #improve_n+1 - EntityGraph focado em ManyToOne para evitar produto cartesiano massivo em listagens de Dashboard/Relatórios
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep", "taskFieldValues", "taskFieldValues.taskFieldDefinition", "slaResults", "slaResults.slaConfig", "taskEvents", "taskEvents.user", "taskEvents.taskStepDefinition"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    List<Task> findAllByCreatedAtBetween(java.time.Instant start, java.time.Instant end);

    // #improve_n+1 - EntityGraph focado em ManyToOne e coleções via SUBSELECT + @Transactional.
    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"taskTemplate", "creator", "group", "currentStep", "taskFieldValues", "taskFieldValues.taskFieldDefinition", "slaResults", "slaResults.slaConfig", "taskEvents", "taskEvents.user", "taskEvents.taskStepDefinition"}, type = org.springframework.data.jpa.repository.EntityGraph.EntityGraphType.LOAD)
    List<Task> findAll(org.springframework.data.jpa.domain.Specification<Task> spec, org.springframework.data.domain.Sort sort);

    @Query("SELECT t.group.name, COUNT(t) FROM Task t GROUP BY t.group.name")
    List<Object[]> countTasksByGroup();

    @Query("SELECT t.group.name, COUNT(t) FROM Task t WHERE t.group IN :groups GROUP BY t.group.name")
    List<Object[]> countTasksByGroupIn(@Param("groups") List<Group> groups);

    @Query("SELECT CAST(t.createdAt AS date) as day, COUNT(t) FROM Task t WHERE t.createdAt >= :start GROUP BY day ORDER BY day")
    List<Object[]> countTasksByDay(@Param("start") java.time.Instant start);

    @Query("SELECT t FROM Task t WHERE t.group = :group AND t.taskTemplate = :template ORDER BY t.createdAt DESC")
    List<Task> findByGroupAndTemplate(@Param("group") Group group, @Param("template") TaskTemplate template);

    @Query("SELECT CAST(t.createdAt AS date) as day, COUNT(t) FROM Task t WHERE t.createdAt >= :start AND t.group IN :groups GROUP BY day ORDER BY day")
    List<Object[]> countTasksByDayAndGroups(@Param("start") java.time.Instant start, @Param("groups") List<Group> groups);
}
