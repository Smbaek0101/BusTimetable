import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;

public class AdminDashboardFrame extends JFrame {

    private CardLayout cardLayout;
    private JPanel mainContentPanel;

    private DefaultTableModel scheduleTableModel;
    private JLabel lblCurrentFilter;

    // 선택된 필터 상태
    private String selectedDayType = "주중";       // 주중, 주말
    private String selectedDirection = "등교";     // 등교, 하교
    private String selectedRoute = "천안역";       // 천안역, 천안아산역, 천안터미널, 온양온천

    public AdminDashboardFrame() {
        setTitle("(가제) 관리자 모드 - 버스 관리 시스템");
        setSize(1250, 720);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        // 1. 상단 헤더 영역
        JPanel topHeader = new JPanel(new FlowLayout(FlowLayout.CENTER));
        topHeader.setBackground(new Color(30, 39, 46));
        topHeader.setBorder(BorderFactory.createEmptyBorder(12, 0, 12, 0));
        JLabel headerTitle = new JLabel("(가제) 관리자 모드 - 시간표 및 시스템 관리");
        headerTitle.setForeground(Color.WHITE);
        headerTitle.setFont(new Font("맑은 고딕", Font.BOLD, 20));
        topHeader.add(headerTitle);
        add(topHeader, BorderLayout.NORTH);

        // 2. 좌측 메뉴 사이드바 (LNAV) - 4개 핵심 메뉴
        JPanel sidebar = new JPanel();
        sidebar.setLayout(new GridLayout(6, 1, 0, 8));
        sidebar.setPreferredSize(new Dimension(210, 0));
        sidebar.setBackground(new Color(47, 54, 64));
        sidebar.setBorder(BorderFactory.createEmptyBorder(15, 10, 15, 10));

        JButton btnDbSchedule = createSidebarButton("■ 시간표 관리");
        JButton btnBusAndDriver = createSidebarButton("■ 버스 / 기사 통합 관리");
        JButton btnBoard = createSidebarButton("■ 게시글 관리");
        JButton btnNotice = createSidebarButton("■ 학생 공지 (타이머)");

        sidebar.add(btnDbSchedule);
        sidebar.add(btnBusAndDriver);
        sidebar.add(btnBoard);
        sidebar.add(btnNotice);
        add(sidebar, BorderLayout.WEST);

        // 3. 중앙 메인 작업 대시보드 (CardLayout)
        cardLayout = new CardLayout();
        mainContentPanel = new JPanel(cardLayout);

        mainContentPanel.add(createDbSchedulePanel(), "DB_SCHEDULE");
        mainContentPanel.add(createBusAndDriverPanel(), "BUS_DRIVER");
        mainContentPanel.add(createBoardPanel(), "BOARD");
        mainContentPanel.add(createNoticeTimerPanel(), "NOTICE");

        add(mainContentPanel, BorderLayout.CENTER);

        // 메뉴 전환 이벤트
        btnDbSchedule.addActionListener(e -> cardLayout.show(mainContentPanel, "DB_SCHEDULE"));
        btnBusAndDriver.addActionListener(e -> cardLayout.show(mainContentPanel, "BUS_DRIVER"));
        btnBoard.addActionListener(e -> cardLayout.show(mainContentPanel, "BOARD"));
        btnNotice.addActionListener(e -> cardLayout.show(mainContentPanel, "NOTICE"));
    }

    private JButton createSidebarButton(String text) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("맑은 고딕", Font.BOLD, 14));
        btn.setForeground(Color.WHITE);
        btn.setBackground(new Color(53, 59, 72));
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setFocusPainted(false);
        btn.setBorder(BorderFactory.createEmptyBorder(10, 15, 10, 10));
        return btn;
    }

    // =========================================================================
    // [화면 1] 시간표 관리 패널 (요일 컬럼 포함 + 4개 노선 경유지 동적 반영)
    // =========================================================================
    private JPanel createDbSchedulePanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        JPanel topWrapper = new JPanel(new BorderLayout(5, 8));

        JPanel titleBar = new JPanel(new BorderLayout());
        JLabel title = new JLabel("■ 시간표 관리");
        title.setFont(new Font("맑은 고딕", Font.BOLD, 18));

        lblCurrentFilter = new JLabel();
        lblCurrentFilter.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        lblCurrentFilter.setForeground(new Color(41, 128, 185));

        titleBar.add(title, BorderLayout.WEST);
        titleBar.add(lblCurrentFilter, BorderLayout.EAST);
        topWrapper.add(titleBar, BorderLayout.NORTH);

        JPanel toolbarPanel = new JPanel(new BorderLayout());
        toolbarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(8, 0, 8, 0)
        ));

        JPanel filterButtonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));

        JButton btnWeekday = createFilterBtn("주중", true);
        JButton btnWeekend = createFilterBtn("주말", false);

        JSeparator sep1 = new JSeparator(SwingConstants.VERTICAL);
        sep1.setPreferredSize(new Dimension(2, 24));

        JButton btnToSchool = createFilterBtn("등교", true);
        JButton btnFromSchool = createFilterBtn("하교", false);

        JSeparator sep2 = new JSeparator(SwingConstants.VERTICAL);
        sep2.setPreferredSize(new Dimension(2, 24));

        JButton btnRouteCheonan = createFilterBtn("🚌 천안역", true);
        JButton btnRouteAsan = createFilterBtn("🚌 천안아산역", false);
        JButton btnRouteTerminal = createFilterBtn("🚌 천안터미널", false);
        JButton btnRouteOnesen = createFilterBtn("🚌 온양온천", false);

        filterButtonsPanel.add(btnWeekday);
        filterButtonsPanel.add(btnWeekend);
        filterButtonsPanel.add(sep1);
        filterButtonsPanel.add(btnToSchool);
        filterButtonsPanel.add(btnFromSchool);
        filterButtonsPanel.add(sep2);
        filterButtonsPanel.add(btnRouteCheonan);
        filterButtonsPanel.add(btnRouteAsan);
        filterButtonsPanel.add(btnRouteTerminal);
        filterButtonsPanel.add(btnRouteOnesen);

        JPanel actionButtonsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        JButton btnAddRow = new JButton("⊕ 추가");
        JButton btnSaveDB = new JButton("💾 저장");
        JButton btnDeleteRow = new JButton("선택 삭제");

        btnAddRow.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnSaveDB.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnSaveDB.setBackground(new Color(46, 204, 113));
        btnSaveDB.setForeground(Color.WHITE);

        actionButtonsPanel.add(btnAddRow);
        actionButtonsPanel.add(btnSaveDB);
        actionButtonsPanel.add(btnDeleteRow);

        toolbarPanel.add(filterButtonsPanel, BorderLayout.WEST);
        toolbarPanel.add(actionButtonsPanel, BorderLayout.EAST);
        topWrapper.add(toolbarPanel, BorderLayout.CENTER);

        panel.add(topWrapper, BorderLayout.NORTH);

        scheduleTableModel = new DefaultTableModel();
        JTable scheduleTable = new JTable(scheduleTableModel);
        scheduleTable.setRowHeight(35);
        scheduleTable.getTableHeader().setFont(new Font("맑은 고딕", Font.BOLD, 13));
        scheduleTable.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        refreshScheduleTable();

        panel.add(new JScrollPane(scheduleTable), BorderLayout.CENTER);

        // 필터 버튼 이벤트
        JButton[] dayBtns = {btnWeekday, btnWeekend};
        btnWeekday.addActionListener(e -> {
            selectedDayType = "주중";
            updateFilterStyle(dayBtns, btnWeekday);
            refreshScheduleTable();
        });
        btnWeekend.addActionListener(e -> {
            selectedDayType = "주말";
            updateFilterStyle(dayBtns, btnWeekend);
            refreshScheduleTable();
        });

        JButton[] dirBtns = {btnToSchool, btnFromSchool};
        btnToSchool.addActionListener(e -> {
            selectedDirection = "등교";
            updateFilterStyle(dirBtns, btnToSchool);
            refreshScheduleTable();
        });
        btnFromSchool.addActionListener(e -> {
            selectedDirection = "하교";
            updateFilterStyle(dirBtns, btnFromSchool);
            refreshScheduleTable();
        });

        // 4개 노선 버튼 모두 포함
        JButton[] routeBtns = {btnRouteCheonan, btnRouteAsan, btnRouteTerminal, btnRouteOnesen};
        btnRouteCheonan.addActionListener(e -> {
            selectedRoute = "천안역";
            updateFilterStyle(routeBtns, btnRouteCheonan);
            refreshScheduleTable();
        });
        btnRouteAsan.addActionListener(e -> {
            selectedRoute = "천안아산역";
            updateFilterStyle(routeBtns, btnRouteAsan);
            refreshScheduleTable();
        });
        btnRouteTerminal.addActionListener(e -> {
            selectedRoute = "천안터미널";
            updateFilterStyle(routeBtns, btnRouteTerminal);
            refreshScheduleTable();
        });
        btnRouteOnesen.addActionListener(e -> {
            selectedRoute = "온양온천";
            updateFilterStyle(routeBtns, btnRouteOnesen);
            refreshScheduleTable();
        });

        // [⊕ 추가] 버튼: 요일 컬럼 포함 구조에 맞춰 행 추가
        btnAddRow.addActionListener(e -> {
            int colCount = scheduleTableModel.getColumnCount();
            Object[] newRow = new Object[colCount];
            newRow[0] = selectedDayType.equals("주중") ? "월" : "토"; // 요일 기본값
            newRow[1] = (scheduleTableModel.getRowCount() + 1) + "회";
            for (int i = 2; i < colCount - 2; i++) {
                newRow[i] = "00:00";
            }
            newRow[colCount - 2] = "미배정";
            newRow[colCount - 1] = "";
            scheduleTableModel.addRow(newRow);
        });

        btnDeleteRow.addActionListener(e -> {
            int selectedRow = scheduleTable.getSelectedRow();
            if (selectedRow != -1) {
                scheduleTableModel.removeRow(selectedRow);
            } else {
                JOptionPane.showMessageDialog(this, "삭제할 시간표 행을 먼저 선택하세요.");
            }
        });

        btnSaveDB.addActionListener(e -> {
            if (scheduleTable.isEditing()) {
                scheduleTable.getCellEditor().stopCellEditing();
            }
            JOptionPane.showMessageDialog(this,
                    "[" + selectedDayType + " / " + selectedDirection + " / " + selectedRoute + "] 시간표가 저장되었습니다.");
        });

        return panel;
    }

    private JButton createFilterBtn(String text, boolean isSelected) {
        JButton btn = new JButton(text);
        btn.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btn.setFocusPainted(false);
        if (isSelected) {
            btn.setBackground(new Color(52, 73, 94));
            btn.setForeground(Color.WHITE);
        } else {
            btn.setBackground(Color.WHITE);
            btn.setForeground(Color.DARK_GRAY);
        }
        return btn;
    }

    private void updateFilterStyle(JButton[] group, JButton activeBtn) {
        for (JButton b : group) {
            b.setBackground(Color.WHITE);
            b.setForeground(Color.DARK_GRAY);
        }
        activeBtn.setBackground(new Color(52, 73, 94));
        activeBtn.setForeground(Color.WHITE);
    }

    private void refreshScheduleTable() {
        scheduleTableModel.setRowCount(0);
        String routePath = "";
        String defaultDay = selectedDayType.equals("주중") ? "월" : "토";

        if (selectedRoute.equals("천안역")) {
            if (selectedDirection.equals("등교")) {
                routePath = "천안역 → 하이렉스파 → 용암마을 → 아산캠퍼스";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "천안역 출발", "하이렉스파", "용암마을", "아산캠퍼스 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "08:00", "08:12", "08:20", "08:35", "김기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "09:00", "09:12", "09:20", "09:35", "이기사", selectedDayType});
            } else {
                routePath = "아산캠퍼스 → 월봉동 1단지 → 쌍용동하이마트 → 천안역";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "아산캠퍼스 출발", "월봉동 1단지", "쌍용동하이마트", "천안역 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "16:10", "16:25", "16:33", "16:50", "김기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "18:10", "18:25", "18:33", "18:50", "이기사", selectedDayType});
            }
        }
        else if (selectedRoute.equals("천안아산역")) {
            if (selectedDirection.equals("등교")) {
                routePath = "천안아산역 → 아산캠퍼스 (직통)";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "천안아산역 출발", "아산캠퍼스 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "08:15", "08:35", "박기사", selectedDayType + " 직통"});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "09:15", "09:35", "박기사", selectedDayType + " 직통"});
            } else {
                routePath = "아산캠퍼스 → 탕정역 → 시티 프라디움 → 천안아산역";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "아산캠퍼스 출발", "탕정역", "시티 프라디움", "천안아산역 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "16:20", "16:30", "16:35", "16:45", "박기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "18:20", "18:30", "18:35", "18:45", "박기사", selectedDayType});
            }
        }
        else if (selectedRoute.equals("천안터미널")) {
            if (selectedDirection.equals("등교")) {
                routePath = "천안터미널 → 두정동 → 서울대정병원 → 갤러리아 → 아산캠퍼스";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "천안터미널 출발", "두정동", "서울대정병원", "갤러리아", "아산캠퍼스 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "07:50", "08:00", "08:08", "08:15", "08:35", "최기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "08:50", "09:00", "09:08", "09:15", "09:35", "최기사", selectedDayType});
            } else {
                routePath = "아산캠퍼스 → 불당상업지구 → 한양병원 → 천안터미널";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "아산캠퍼스 출발", "불당상업지구", "한양병원", "천안터미널 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "16:00", "16:18", "16:28", "16:45", "최기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "18:00", "18:18", "18:28", "18:45", "최기사", selectedDayType});
            }
        }
        else if (selectedRoute.equals("온양온천")) {
            if (selectedDirection.equals("등교")) {
                routePath = "주은아파트 → 온양온천역 → 아산터미널 → 권곡초 → 아산캠퍼스";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "주은아파트", "온양온천역", "아산터미널", "권곡초", "아산캠퍼스 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "08:10", "08:18", "08:23", "08:28", "08:40", "정기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "09:10", "09:18", "09:23", "09:28", "09:40", "정기사", selectedDayType});
            } else {
                routePath = "아산캠퍼스 → 주은아파트 → 온양온천역 → 아산터미널 → 권곡초 → 아산캠퍼스";
                scheduleTableModel.setColumnIdentifiers(new String[]{
                        "요일", "회차", "아산캠퍼스 출발", "주은아파트", "온양온천역", "아산터미널", "권곡초", "아산캠퍼스 도착", "담당 기사", "비고"
                });
                scheduleTableModel.addRow(new Object[]{defaultDay, "1회", "16:10", "16:20", "16:28", "16:33", "16:38", "16:50", "정기사", selectedDayType});
                scheduleTableModel.addRow(new Object[]{defaultDay, "2회", "18:10", "18:20", "18:28", "18:33", "18:38", "18:50", "정기사", selectedDayType});
            }
        }

        lblCurrentFilter.setText("[" + selectedDayType + " / " + selectedDirection + "] " + routePath);
    }

    // =========================================================================
    // [화면 2] 버스기사 관리 & 버스/노선 정보 관리 통합 탭 (상태 제거 & 2줄 배치)
    // =========================================================================
    private JPanel createBusAndDriverPanel() {
        JPanel panel = createBasePanel("■ 버스기사 및 버스/노선 통합 관리");

        // --- [좌측] 버스기사 관리 패널 ---
        JPanel driverPanel = new JPanel(new BorderLayout(5, 8));
        driverPanel.setBorder(BorderFactory.createTitledBorder("1. 버스기사 관리 (추가 / 제거)"));

        String[] driverCols = {"기사 ID", "이름", "연락처"};
        Object[][] driverData = {
                {"drv01", "김철수", "010-1234-5678"},
                {"drv02", "이영호", "010-2345-6789"},
                {"drv03", "박민수", "010-3456-7890"}
        };
        DefaultTableModel driverModel = new DefaultTableModel(driverData, driverCols);
        JTable driverTable = new JTable(driverModel);
        driverTable.setRowHeight(30);
        driverPanel.add(new JScrollPane(driverTable), BorderLayout.CENTER);

        JPanel driverBottom = new JPanel(new GridLayout(2, 1, 0, 2));

        JPanel driverInputRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        JTextField txtDriverId = new JTextField(6);
        JTextField txtDriverName = new JTextField(6);
        JTextField txtDriverPhone = new JTextField(9);
        driverInputRow.add(new JLabel("ID:"));
        driverInputRow.add(txtDriverId);
        driverInputRow.add(new JLabel("이름:"));
        driverInputRow.add(txtDriverName);
        driverInputRow.add(new JLabel("연락처:"));
        driverInputRow.add(txtDriverPhone);

        JPanel driverBtnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 2));
        JButton btnAddDriver = new JButton("기사 추가");
        JButton btnDelDriver = new JButton("선택 제거");
        driverBtnRow.add(btnAddDriver);
        driverBtnRow.add(btnDelDriver);

        driverBottom.add(driverInputRow);
        driverBottom.add(driverBtnRow);
        driverPanel.add(driverBottom, BorderLayout.SOUTH);

        btnAddDriver.addActionListener(e -> {
            if (!txtDriverId.getText().isEmpty() && !txtDriverName.getText().isEmpty()) {
                driverModel.addRow(new Object[]{txtDriverId.getText(), txtDriverName.getText(), txtDriverPhone.getText()});
                txtDriverId.setText("");
                txtDriverName.setText("");
                txtDriverPhone.setText("");
            } else {
                JOptionPane.showMessageDialog(this, "기사 ID와 이름을 입력하세요.");
            }
        });
        btnDelDriver.addActionListener(e -> {
            int row = driverTable.getSelectedRow();
            if (row != -1) driverModel.removeRow(row);
            else JOptionPane.showMessageDialog(this, "제거할 기사를 선택하세요.");
        });

        // --- [우측] 버스 및 노선 정보 관리 패널 ---
        JPanel busPanel = new JPanel(new BorderLayout(5, 8));
        busPanel.setBorder(BorderFactory.createTitledBorder("2. 버스 및 노선 정보 관리"));

        String[] busCols = {"차량번호", "노선명"};
        Object[][] busData = {
                {"12가 3456", "천안역"},
                {"34나 7890", "천안아산역"},
                {"56다 1122", "천안터미널"},
                {"78라 9988", "온양온천"}
        };
        DefaultTableModel busModel = new DefaultTableModel(busData, busCols);
        JTable busTable = new JTable(busModel);
        busTable.setRowHeight(30);
        busPanel.add(new JScrollPane(busTable), BorderLayout.CENTER);

        JPanel busBottom = new JPanel(new GridLayout(2, 1, 0, 2));

        JPanel busInputRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        JTextField txtBusNum = new JTextField(10);
        JComboBox<String> cmbBusRoute = new JComboBox<>(new String[]{"천안역", "천안아산역", "천안터미널", "온양온천"});
        busInputRow.add(new JLabel("차량번호:"));
        busInputRow.add(txtBusNum);
        busInputRow.add(new JLabel("노선명:"));
        busInputRow.add(cmbBusRoute);

        JPanel busBtnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 2));
        JButton btnAddBus = new JButton("버스 추가");
        JButton btnDelBus = new JButton("버스 삭제");
        busBtnRow.add(btnAddBus);
        busBtnRow.add(btnDelBus);

        busBottom.add(busInputRow);
        busBottom.add(busBtnRow);
        busPanel.add(busBottom, BorderLayout.SOUTH);

        btnAddBus.addActionListener(e -> {
            if (!txtBusNum.getText().isEmpty()) {
                busModel.addRow(new Object[]{txtBusNum.getText(), cmbBusRoute.getSelectedItem()});
                txtBusNum.setText("");
            } else {
                JOptionPane.showMessageDialog(this, "차량번호를 입력하세요.");
            }
        });
        btnDelBus.addActionListener(e -> {
            int row = busTable.getSelectedRow();
            if (row != -1) busModel.removeRow(row);
            else JOptionPane.showMessageDialog(this, "삭제할 버스를 선택하세요.");
        });

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, driverPanel, busPanel);
        splitPane.setDividerLocation(490);
        splitPane.setResizeWeight(0.5);
        panel.add(splitPane, BorderLayout.CENTER);

        return panel;
    }

    // =========================================================================
    // [화면 3] 게시글 관리 패널
    // =========================================================================
    private JPanel createBoardPanel() {
        JPanel panel = createBasePanel("■ 게시글 관리");
        String[] cols = {"Num", "Title", "Author", "Date"};
        Object[][] data = {
                {"1", "천안터미널 등교 시간표 문의", "학생A", "2026-11-14"},
                {"2", "분실물 습득 안내", "김기사", "2026-11-15"}
        };
        JTable table = new JTable(new DefaultTableModel(data, cols));
        table.setRowHeight(30);
        JTextArea detailArea = new JTextArea("게시글을 선택하면 상세 내용이 표시됩니다.");
        detailArea.setBorder(BorderFactory.createTitledBorder("상세 내용"));
        detailArea.setEditable(false);

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), new JScrollPane(detailArea));
        splitPane.setDividerLocation(500);
        panel.add(splitPane, BorderLayout.CENTER);

        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottomPanel.add(new JButton("선택 게시글 삭제"));
        panel.add(bottomPanel, BorderLayout.SOUTH);
        return panel;
    }

    // =========================================================================
    // [화면 4] 학생 위주 공지 및 타이머 예약 패널
    // =========================================================================
    private JPanel createNoticeTimerPanel() {
        JPanel panel = createBasePanel("■ 학생 위주 공지 및 타이머 예약 발송");
        JPanel centerForm = new JPanel(new BorderLayout(10, 10));
        JPanel titleRow = new JPanel(new BorderLayout(5, 5));
        titleRow.add(new JLabel("공지 제목: "), BorderLayout.WEST);
        titleRow.add(new JTextField(), BorderLayout.CENTER);

        JTextArea contentArea = new JTextArea();
        contentArea.setBorder(BorderFactory.createTitledBorder("공지 내용 입력"));

        centerForm.add(titleRow, BorderLayout.NORTH);
        centerForm.add(new JScrollPane(contentArea), BorderLayout.CENTER);
        panel.add(centerForm, BorderLayout.CENTER);

        JPanel timerPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JCheckBox chkTimer = new JCheckBox("예약 발송 활성화");
        JTextField txtTime = new JTextField("08:00", 6);
        timerPanel.add(chkTimer);
        timerPanel.add(new JLabel("발송 시간(HH:mm):"));
        timerPanel.add(txtTime);
        timerPanel.add(new JButton("즉시 공지 등록"));
        timerPanel.add(new JButton("예약 등록"));
        panel.add(timerPanel, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel createBasePanel(String titleText) {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));
        JLabel title = new JLabel(titleText);
        title.setFont(new Font("맑은 고딕", Font.BOLD, 18));
        title.setBorder(BorderFactory.createEmptyBorder(0, 0, 10, 0));
        panel.add(title, BorderLayout.NORTH);
        return panel;
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            new AdminDashboardFrame().setVisible(true);
        });
    }
}
//hmm