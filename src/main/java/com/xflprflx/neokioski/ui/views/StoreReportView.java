package com.xflprflx.neokioski.ui.views;

import com.xflprflx.neokioski.security.RequiresAccess;
import com.xflprflx.neokioski.models.enums.AccessResource;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.datepicker.DatePicker;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.component.notification.NotificationVariant;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.StreamResource;
import com.xflprflx.neokioski.repositories.StoreReportConfigRepository;
import com.xflprflx.neokioski.services.PdfService;
import com.xflprflx.neokioski.services.TaskService;
import com.xflprflx.neokioski.ui.utils.TaskUIUtils;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * View dedicada à exibição dos relatórios de uma unidade/loja específica com opções de exportação (PDF/Excel).
 */
@PermitAll
@RequiresAccess(AccessResource.STORE_REPORT)
@Route(value = "relatorio-loja", layout = MainLayout.class)
@PageTitle("Relatório de Loja | NeoKioski")
public class StoreReportView extends VerticalLayout {

    private final TaskService taskService;
    private final PdfService pdfService;
    private final StoreReportConfigRepository configRepository;
    private final Grid<TaskService.StoreReportEntry> grid = new Grid<>(TaskService.StoreReportEntry.class, false);
    private final DatePicker startDatePicker = new DatePicker("Data Inicial");
    private final DatePicker endDatePicker = new DatePicker("Data Final");

    {
        startDatePicker.setLocale(Locale.forLanguageTag("pt-BR"));
        startDatePicker.setI18n(TaskUIUtils.getPtBrI18n());
        endDatePicker.setLocale(Locale.forLanguageTag("pt-BR"));
        endDatePicker.setI18n(TaskUIUtils.getPtBrI18n());
    }

    private final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
            .withZone(ZoneId.systemDefault());

    public StoreReportView(TaskService taskService, PdfService pdfService, StoreReportConfigRepository configRepository) {
        this.taskService = taskService;
        this.pdfService = pdfService;
        this.configRepository = configRepository;

        setSizeFull();
        setPadding(true);

        H2 title = new H2("Relatório de Loja");
        
        startDatePicker.setValue(LocalDate.now());
        endDatePicker.setValue(LocalDate.now());

        startDatePicker.addValueChangeListener(e -> updateGrid());
        endDatePicker.addValueChangeListener(e -> updateGrid());

        Button downloadPdfBtn = new Button("Baixar PDF", new Icon(VaadinIcon.DOWNLOAD));
        downloadPdfBtn.addThemeName("primary");
        downloadPdfBtn.addClickListener(e -> downloadPdf());

        HorizontalLayout filters = new HorizontalLayout(startDatePicker, endDatePicker, downloadPdfBtn);
        filters.setAlignItems(Alignment.BASELINE);

        configureGrid();

        /*
         * Adiciona o(s) componente(s) visual(is) ao layout atual do Vaadin.
         */
        add(title, filters, grid);
        setFlexGrow(1, grid);

        updateGrid();
    }

    /**
     * métodx ou construtor responsável por inicializar componentes visuais, vincular dados (binder) ou tratar eventos de UI.
     */
    private void configureGrid() {
        grid.setSizeFull();
        grid.addColumn(TaskService.StoreReportEntry::taskId).setHeader("ID").setSortable(true).setWidth("80px").setFlexGrow(0);
        grid.addColumn(TaskService.StoreReportEntry::templateName).setHeader("Tarefa").setSortable(true);
        grid.addColumn(entry -> formatter.format(entry.createdAt())).setHeader("Criação").setSortable(true);
        grid.addColumn(entry -> formatter.format(entry.collectedAt())).setHeader("Coleta").setSortable(true);
        grid.addColumn(TaskService.StoreReportEntry::creatorName).setHeader("Criador").setSortable(true);
        grid.addColumn(TaskService.StoreReportEntry::collectorName).setHeader("Finalizado por").setSortable(true);
        grid.addColumn(TaskService.StoreReportEntry::deliveryNumber).setHeader("Delivery").setSortable(true);
        
        grid.getColumns().forEach(col -> col.setAutoWidth(true));
    }

    /**
     * métodx ou construtor responsável por inicializar componentes visuais, vincular dados (binder) ou tratar eventos de UI.
     */
    private void updateGrid() {
        /*
         * Verifica uma condição lógica para alterar o estado ou exibição de um componente na interface.
         */
        if (startDatePicker.getValue() == null || endDatePicker.getValue() == null) return;

        Instant start = startDatePicker.getValue().atStartOfDay(ZoneId.systemDefault()).toInstant();
        Instant end = endDatePicker.getValue().atTime(23, 59, 59, 999_000_000).atZone(ZoneId.systemDefault()).toInstant();

        List<TaskService.StoreReportEntry> data = taskService.getStoreReportData(start, end);
        grid.setItems(data);
    }

    /**
     * métodx ou construtor responsável por inicializar componentes visuais, vincular dados (binder) ou tratar eventos de UI.
     */
    private void downloadPdf() {
        /*
         * Verifica uma condição lógica para alterar o estado ou exibição de um componente na interface.
         */
        if (startDatePicker.getValue() == null || endDatePicker.getValue() == null) return;

        LocalDate startDay = startDatePicker.getValue();
        LocalDate endDay = endDatePicker.getValue();

        // Validar vigência para cada dia no intervalo
        LocalDate current = startDay;
        while (!current.isAfter(endDay)) {
            /*
             * Verifica uma condição lógica para alterar o estado ou exibição de um componente na interface.
             */
            if (configRepository.findActiveConfig(current).isEmpty()) {
                Notification notification = Notification.show(
                    "Não há modelo de relatório cadastrado para o dia " + 
                    current.format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) + 
                    ". Por favor, cadastre um modelo de vigência antes de gerar o relatório.",
                    5000, Notification.Position.MIDDLE
                );
                notification.addThemeVariants(NotificationVariant.LUMO_ERROR);
                return;
            }
            current = current.plusDays(1);
        }

        Instant start = startDay.atStartOfDay(ZoneId.systemDefault()).toInstant();
        Instant end = endDay.atTime(23, 59, 59, 999_000_000).atZone(ZoneId.systemDefault()).toInstant();

        List<TaskService.StoreReportEntry> data = taskService.getStoreReportData(start, end);

        /*
         * Verifica uma condição lógica para alterar o estado ou exibição de um componente na interface.
         */
        if (data.isEmpty()) {
            Notification.show("Nenhum dado encontrado para o período selecionado.");
            return;
        }

        StreamResource resource = new StreamResource("Relatorio_Loja.pdf", 
            () -> pdfService.generateStoreReportPdf(data));
        
        Anchor downloadAnchor = new Anchor(resource, "");
        downloadAnchor.getElement().setAttribute("download", true);
        downloadAnchor.getElement().getStyle().set("display", "none");
        /*
         * Adiciona o(s) componente(s) visual(is) ao layout atual do Vaadin.
         */
        add(downloadAnchor);
        downloadAnchor.getElement().executeJs("this.click()");
    }
}
