import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

public class AdminDashboardFrame extends JFrame {

    private CardLayout cardLayout;
    private JPanel mainContentPanel;

    private DefaultTableModel scheduleTableModel;
    private DefaultTableModel driverBusTableModel;
    private DefaultTableModel boardTableModel;
    private JTable boardTable;
    private JLabel lblBoardStatus;
    private JButton btnBoardMenu;      // 사이드바 [게시글 관리] (안 본 새 글 수 표시)
    private int unseenPosts;
    private DefaultTableModel noticeTableModel;
    private List<BoardDAO.NoticeAdminRow> noticeRows = new java.util.ArrayList<>();
    private List<ShuttleDTO.PostInfo> boardPosts = new java.util.ArrayList<>();
    private JLabel lblCurrentFilter;
    private JLabel lblRoutePath;

    private String selectedDayType = "주중";
    private String selectedRoute = "천안역";
    private String selectedDirection = "전체";
    private String selectedSpecificDay = "전체요일";
    private String selectedSortBy = "순번순";

    private final ShuttleAdminService adminService = new ShuttleAdminService();
    private final ShuttleServer shuttleServer = new ShuttleServer(adminService);

    public AdminDashboardFrame() {
        setTitle("선문대 셔틀 관리자");
        setSize(1320, 760);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        JPanel topHeader = new JPanel(new FlowLayout(FlowLayout.CENTER));
        topHeader.setBackground(new Color(30, 39, 46));
        topHeader.setBorder(BorderFactory.createEmptyBorder(12, 0, 12, 0));
        JLabel headerTitle = new JLabel("선문대 셔틀 관리자 - 시간표 및 시스템 관리");
        headerTitle.setForeground(Color.WHITE);
        headerTitle.setFont(new Font("맑은 고딕", Font.BOLD, 20));
        topHeader.add(headerTitle);
        add(topHeader, BorderLayout.NORTH);

        JPanel sidebar = new JPanel();
        sidebar.setLayout(new GridLayout(7, 1, 0, 8));
        sidebar.setPreferredSize(new Dimension(210, 0));
        sidebar.setBackground(new Color(47, 54, 64));
        sidebar.setBorder(BorderFactory.createEmptyBorder(15, 10, 15, 10));

        JButton btnDbSchedule = createSidebarButton("■ 시간표 관리");
        JButton btnLive = createSidebarButton("■ 실시간 운행 현황");
        JButton btnBusAndDriver = createSidebarButton("■ 버스 / 기사 통합 관리");
        JButton btnBoard = createSidebarButton("■ 게시글 관리");
        btnBoardMenu = btnBoard;
        JButton btnNotice = createSidebarButton("■ 학생 공지 (타이머)");
        JButton btnServer = createSidebarButton("■ 앱 연동 서버");

        sidebar.add(btnDbSchedule);
        sidebar.add(btnLive);
        sidebar.add(btnBusAndDriver);
        sidebar.add(btnBoard);
        sidebar.add(btnNotice);
        sidebar.add(btnServer);
        add(sidebar, BorderLayout.WEST);

        cardLayout = new CardLayout();
        mainContentPanel = new JPanel(cardLayout);

        mainContentPanel.add(createDbSchedulePanel(), "DB_SCHEDULE");
        mainContentPanel.add(createBusAndDriverPanel(), "BUS_DRIVER");
        mainContentPanel.add(createBoardPanel(), "BOARD");
        mainContentPanel.add(createNoticeTimerPanel(), "NOTICE");
        mainContentPanel.add(createServerPanel(), "SERVER");
        mainContentPanel.add(createLivePanel(), "LIVE");

        add(mainContentPanel, BorderLayout.CENTER);

        btnServer.addActionListener(e -> cardLayout.show(mainContentPanel, "SERVER"));

        // 관리자 프로그램을 켜면 앱 연동 서버도 자동으로 시작 (실패하면 안내 후 [서버 시작] 버튼으로 다시 시도)
        SwingUtilities.invokeLater(() -> {
            try {
                shuttleServer.start();
            } catch (java.io.IOException ex) {
                JOptionPane.showMessageDialog(this,
                        "앱 연동 서버를 자동으로 시작하지 못했습니다: " + ex.getMessage()
                                + "\n(포트 " + ShuttleServer.PORT + " 를 다른 프로그램이 쓰고 있는지 확인한 뒤,"
                                + "\n [앱 연동 서버] 메뉴에서 [서버 시작]을 눌러 주세요.)",
                        "서버 오류", JOptionPane.WARNING_MESSAGE);
            }
        });

        // 창을 닫을 때 접속 중인 앱에 SERVER_SHUTDOWN 을 보내고 서버 정리
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                shuttleServer.stop();
            }
        });

        btnDbSchedule.addActionListener(e -> {
            refreshScheduleTable();
            cardLayout.show(mainContentPanel, "DB_SCHEDULE");
        });
        btnBusAndDriver.addActionListener(e -> {
            refreshDriverBusTable();
            cardLayout.show(mainContentPanel, "BUS_DRIVER");
        });
        btnBoard.addActionListener(e -> {
            unseenPosts = 0;
            updateBoardBadge();
            refreshBoardTable();
            cardLayout.show(mainContentPanel, "BOARD");
        });
        btnLive.addActionListener(e -> {
            refreshLiveTable();
            cardLayout.show(mainContentPanel, "LIVE");
        });
        btnNotice.addActionListener(e -> {
            refreshNoticeTable();
            cardLayout.show(mainContentPanel, "NOTICE");
        });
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

        JPanel toolbarPanel = new JPanel(new GridLayout(3, 1, 0, 6));
        toolbarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(8, 0, 8, 0)
        ));

        JPanel filterButtonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 0));

        JButton btnWeekday = createFilterBtn("주중", true);
        JButton btnWeekend = createFilterBtn("주말", false);

        JSeparator sep1 = new JSeparator(SwingConstants.VERTICAL);
        sep1.setPreferredSize(new Dimension(2, 24));

        JButton btnAllDir = createFilterBtn("전체", true);
        JButton btnToSchool = createFilterBtn("등교", false);
        JButton btnFromSchool = createFilterBtn("하교", false);

        JSeparator sep2 = new JSeparator(SwingConstants.VERTICAL);
        sep2.setPreferredSize(new Dimension(2, 24));

        JButton btnRouteCheonan = createFilterBtn("천안역", true);
        JButton btnRouteAsan = createFilterBtn("천안아산역", false);
        JButton btnRouteTerminal = createFilterBtn("천안터미널", false);
        JButton btnRouteOnesen = createFilterBtn("온양온천", false);

        filterButtonsPanel.add(btnWeekday);
        filterButtonsPanel.add(btnWeekend);
        filterButtonsPanel.add(sep1);
        filterButtonsPanel.add(btnAllDir);
        filterButtonsPanel.add(btnToSchool);
        filterButtonsPanel.add(btnFromSchool);
        filterButtonsPanel.add(sep2);
        filterButtonsPanel.add(btnRouteCheonan);
        filterButtonsPanel.add(btnRouteAsan);
        filterButtonsPanel.add(btnRouteTerminal);
        filterButtonsPanel.add(btnRouteOnesen);

        // 노선별 실제 등교/하교 경유 경로 안내 바
        JPanel routePathBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 2));
        routePathBar.setBackground(new Color(245, 247, 250));
        lblRoutePath = new JLabel();
        lblRoutePath.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        lblRoutePath.setForeground(new Color(44, 62, 80));
        routePathBar.add(lblRoutePath);

        JPanel secondRowPanel = new JPanel(new BorderLayout());

        JPanel sortFilterPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JComboBox<String> cmbSortBy = new JComboBox<>(new String[]{"순번순", "출발시간순", "요일별"});
        JComboBox<String> cmbDayFilter = new JComboBox<>(new String[]{"전체요일", "월", "화", "수", "목", "금"});
        cmbDayFilter.setEnabled(false);

        cmbSortBy.addActionListener(e -> {
            selectedSortBy = (String) cmbSortBy.getSelectedItem();
            boolean isDaySort = "요일별".equals(selectedSortBy);
            if (!isDaySort) {
                selectedSpecificDay = "전체요일";
                cmbDayFilter.setSelectedIndex(0);
            }
            cmbDayFilter.setEnabled(isDaySort);
            refreshScheduleTable();
        });

        cmbDayFilter.addActionListener(e -> {
            if (cmbDayFilter.getSelectedItem() != null) {
                selectedSpecificDay = (String) cmbDayFilter.getSelectedItem();
                refreshScheduleTable();
            }
        });

        sortFilterPanel.add(new JLabel("정렬 기준:"));
        sortFilterPanel.add(cmbSortBy);
        sortFilterPanel.add(Box.createHorizontalStrut(8));
        sortFilterPanel.add(new JLabel("요일 필터:"));
        sortFilterPanel.add(cmbDayFilter);

        JPanel actionButtonsPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton btnAssignDriver = new JButton("기사 배정");
        JButton btnAddRow = new JButton("+ 추가");
        JButton btnSaveDB = new JButton("저장");
        JButton btnDeleteRow = new JButton("선택 삭제");

        btnAssignDriver.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnAssignDriver.setBackground(new Color(52, 152, 219));
        btnAssignDriver.setForeground(Color.WHITE);

        btnAddRow.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnSaveDB.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnSaveDB.setBackground(new Color(46, 204, 113));
        btnSaveDB.setForeground(Color.WHITE);

        actionButtonsPanel.add(btnAssignDriver);
        actionButtonsPanel.add(btnAddRow);
        actionButtonsPanel.add(btnSaveDB);
        actionButtonsPanel.add(btnDeleteRow);

        secondRowPanel.add(sortFilterPanel, BorderLayout.WEST);
        secondRowPanel.add(actionButtonsPanel, BorderLayout.EAST);

        toolbarPanel.add(filterButtonsPanel);
        toolbarPanel.add(routePathBar);
        toolbarPanel.add(secondRowPanel);
        topWrapper.add(toolbarPanel, BorderLayout.CENTER);

        panel.add(topWrapper, BorderLayout.NORTH);

        scheduleTableModel = new DefaultTableModel() {
            @Override
            public boolean isCellEditable(int row, int column) {
                if (getColumnCount() <= 1) return false;                       // 안내 메시지 행
                String fourth = getColumnName(3);
                if ("등교 운행노선".equals(fourth) || "하교 운행노선".equals(fourth)) return false; // 필터 보기는 조회 전용
                String name = getColumnName(column);
                // ID·순번·담당기사는 직접 수정 시 저장 로직이 깨지므로 잠금 (기사는 [기사 배정] 버튼 사용)
                return !("ID".equals(name) || "순번".equals(name) || "담당 기사 (전담차량)".equals(name));
            }
        };
        JTable scheduleTable = new JTable(scheduleTableModel);
        scheduleTable.setRowHeight(35);
        scheduleTable.getTableHeader().setFont(new Font("맑은 고딕", Font.BOLD, 13));
        scheduleTable.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        scheduleTable.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object val, boolean isSel, boolean hasFocus, int row, int col) {
                Component c = super.getTableCellRendererComponent(tbl, val, isSel, hasFocus, row, col);
                if (!isSel) {
                    boolean hasStudentHall = false;
                    for (int i = 0; i < tbl.getColumnCount(); i++) {
                        Object cell = tbl.getValueAt(row, i);
                        if (cell != null && cell.toString().contains("가능(적색)")) {
                            hasStudentHall = true;
                            break;
                        }
                    }
                    c.setBackground(hasStudentHall ? new Color(255, 240, 243) : Color.WHITE);
                }
                c.setForeground(Color.BLACK);
                return c;
            }
        });

        refreshScheduleTable();

        panel.add(new JScrollPane(scheduleTable), BorderLayout.CENTER);

        JButton[] dayBtns = {btnWeekday, btnWeekend};
        btnWeekday.addActionListener(e -> {
            selectedDayType = "주중";
            selectedSpecificDay = "전체요일";
            cmbDayFilter.setModel(new DefaultComboBoxModel<>(new String[]{"전체요일", "월", "화", "수", "목", "금"}));
            cmbDayFilter.setEnabled("요일별".equals(selectedSortBy));
            updateFilterStyle(dayBtns, btnWeekday);
            refreshScheduleTable();
        });
        btnWeekend.addActionListener(e -> {
            selectedDayType = "주말";
            selectedSpecificDay = "전체요일";
            cmbDayFilter.setModel(new DefaultComboBoxModel<>(new String[]{"전체요일", "토", "일"}));
            cmbDayFilter.setEnabled("요일별".equals(selectedSortBy));
            updateFilterStyle(dayBtns, btnWeekend);
            refreshScheduleTable();
        });

        JButton[] dirBtns = {btnAllDir, btnToSchool, btnFromSchool};
        btnAllDir.addActionListener(e -> {
            selectedDirection = "전체";
            updateFilterStyle(dirBtns, btnAllDir);
            refreshScheduleTable();
        });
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

        btnAssignDriver.addActionListener(e -> {
            int selectedRow = scheduleTable.getSelectedRow();
            if (selectedRow == -1 || scheduleTableModel.getColumnCount() <= 1) {
                JOptionPane.showMessageDialog(this, "기사를 배정할 시간표 행을 먼저 선택하세요.");
                return;
            }

            int colCount = scheduleTableModel.getColumnCount();
            int dispatchId = Integer.parseInt(scheduleTableModel.getValueAt(selectedRow, 0).toString());
            String turnText = scheduleTableModel.getValueAt(selectedRow, 2).toString();
            String busCountText = scheduleTableModel.getValueAt(selectedRow, colCount - 3).toString().replaceAll("[^0-9]", "");
            int busCount = busCountText.isEmpty() ? 1 : Math.max(1, Integer.parseInt(busCountText));

            try {
                // 임시 배정(날짜별) / 영구 변경(기본 담당) 선택 + 시간 겹침 경고
                new DriverAssignDialog(this, adminService, dispatchId, turnText, busCount,
                        this::onScheduleChanged).setVisible(true);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "기사 배정 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
            }
        });

        btnAddRow.addActionListener(e -> {
            if (selectedRoute.contains("온양") && !"주중".equals(selectedDayType)) {
                JOptionPane.showMessageDialog(this, "온양온천역 노선은 주중(평일)에만 추가할 수 있습니다.");
                return;
            }
            ScheduleAddDialog dialog = new ScheduleAddDialog(
                    this, adminService, selectedDayType, selectedRoute, this::onScheduleChanged
            );
            dialog.setVisible(true);
        });

        btnDeleteRow.addActionListener(e -> {
            int selectedRow = scheduleTable.getSelectedRow();
            if (selectedRow == -1 || scheduleTableModel.getColumnCount() <= 1) {
                JOptionPane.showMessageDialog(this, "삭제할 시간표 행을 먼저 선택하세요.");
                return;
            }

            int dispatchId = Integer.parseInt(scheduleTableModel.getValueAt(selectedRow, 0).toString());
            String turnText = scheduleTableModel.getValueAt(selectedRow, 2).toString();

            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "선택한 [" + turnText + " (ID: " + dispatchId + ")] 시간표를 DB에서 삭제하시겠습니까?",
                    "삭제 확인",
                    JOptionPane.YES_NO_OPTION
            );

            if (confirm == JOptionPane.YES_OPTION) {
                try {
                    adminService.deleteScheduleRow(dispatchId);
                    JOptionPane.showMessageDialog(this, "삭제 및 ID/순번 재정렬이 완료되었습니다.");
                    onScheduleChanged();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "삭제 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        btnSaveDB.addActionListener(e -> {
            try {
                if (scheduleTable.isEditing()) {
                    scheduleTable.getCellEditor().stopCellEditing();
                }
                adminService.saveScheduleFromTable(scheduleTableModel);
                JOptionPane.showMessageDialog(this, "수정된 시간표가 DB에 저장되었습니다.");
                onScheduleChanged();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "저장 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
            }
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

    /** 시간표·기사 배정을 바꾼 뒤: 표를 다시 그리고 접속 중인 앱에 SCHEDULE_UPDATED 알림 */
    private void onScheduleChanged() {
        refreshScheduleTable();
        shuttleServer.notifyScheduleUpdated(null);
    }

    private void refreshScheduleTable() {
        try {
            adminService.loadScheduleToTable(
                    scheduleTableModel, selectedDayType, selectedRoute,
                    selectedDirection, selectedSpecificDay, selectedSortBy
            );
            lblCurrentFilter.setText("[" + selectedDayType + " / " + selectedRoute + " / " + selectedDirection +
                    " / " + selectedSpecificDay + " / " + selectedSortBy + "]");

            String[] paths = adminService.getRoutePaths(selectedDayType, selectedRoute);
            if ("등교".equals(selectedDirection)) {
                lblRoutePath.setText("▶ [등교 노선] " + paths[0]);
            } else if ("하교".equals(selectedDirection)) {
                lblRoutePath.setText("▶ [하교 노선] " + paths[1]);
            } else {
                lblRoutePath.setText("▶ [등교] " + paths[0] + "   |   [하교] " + paths[1]);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "시간표 로드 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    private JPanel createBusAndDriverPanel() {
        JPanel panel = new JPanel(new BorderLayout(10, 10));
        panel.setBorder(BorderFactory.createEmptyBorder(15, 15, 15, 15));

        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(0, 0, 10, 0)
        ));

        JLabel title = new JLabel("■ 버스기사 및 전담 버스 1:1 통합 관리");
        title.setFont(new Font("맑은 고딕", Font.BOLD, 18));

        JPanel btnGroup = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        JButton btnAddDriverBus = new JButton("+ 기사 & 버스 추가");
        JButton btnDelDriverBus = new JButton("선택 동시 삭제");
        JButton btnEditDriverBus = new JButton("선택 정보 수정");
        btnEditDriverBus.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnEditDriverBus.setFocusPainted(false);

        btnAddDriverBus.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnAddDriverBus.setBackground(new Color(46, 204, 113));
        btnAddDriverBus.setForeground(Color.WHITE);
        btnAddDriverBus.setFocusPainted(false);

        btnDelDriverBus.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnDelDriverBus.setBackground(new Color(231, 76, 60));
        btnDelDriverBus.setForeground(Color.WHITE);
        btnDelDriverBus.setFocusPainted(false);

        btnGroup.add(btnAddDriverBus);
        btnGroup.add(btnEditDriverBus);
        btnGroup.add(btnDelDriverBus);

        topBar.add(title, BorderLayout.WEST);
        topBar.add(btnGroup, BorderLayout.EAST);
        panel.add(topBar, BorderLayout.NORTH);

        String[] cols = {"기사 ID", "기사 성함", "연락처", "차량 ID", "전담 차량번호", "좌석 정원"};
        driverBusTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable driverBusTable = new JTable(driverBusTableModel);
        driverBusTable.setRowHeight(35);
        driverBusTable.getTableHeader().setFont(new Font("맑은 고딕", Font.BOLD, 13));
        driverBusTable.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        driverBusTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);

        refreshDriverBusTable();

        panel.add(new JScrollPane(driverBusTable), BorderLayout.CENTER);

        JLabel lblHint = new JLabel("※ 한 명의 버스기사와 한 대의 전담 차량이 1:1로 매칭됩니다. 삭제 시 기사 계정과 전담 차량이 동시에 삭제됩니다.");
        lblHint.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        lblHint.setForeground(Color.DARK_GRAY);
        panel.add(lblHint, BorderLayout.SOUTH);

        btnAddDriverBus.addActionListener(e -> {
            DriverBusAddDialog dialog = new DriverBusAddDialog(
                    this, adminService, this::refreshDriverBusTable
            );
            dialog.setVisible(true);
        });

        // 연락처·비밀번호 재설정·차량번호·정원 수정 (행을 더블클릭해도 열림)
        Runnable openEdit = () -> {
            int row = driverBusTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(this, "수정할 기사/차량 행을 먼저 선택하세요.");
                return;
            }
            String driverId = driverBusTableModel.getValueAt(row, 0).toString();
            new DriverBusEditDialog(this, adminService, shuttleServer, driverId,
                    driverBusTableModel.getValueAt(row, 1).toString(),
                    driverBusTableModel.getValueAt(row, 2).toString(),
                    driverBusTableModel.getValueAt(row, 4).toString(),
                    driverBusTableModel.getValueAt(row, 5).toString().replaceAll("[^0-9]", ""),
                    () -> {
                        refreshDriverBusTable();
                        onScheduleChanged();   // 시간표 표의 "담당 기사 (전담차량)" 표시도 바뀜
                    }).setVisible(true);
        };
        btnEditDriverBus.addActionListener(e -> openEdit.run());
        driverBusTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && driverBusTable.getSelectedRow() >= 0) openEdit.run();
            }
        });

        btnDelDriverBus.addActionListener(e -> {
            int row = driverBusTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(this, "삭제할 기사/차량 행을 먼저 선택하세요.");
                return;
            }

            String driverId = driverBusTableModel.getValueAt(row, 0).toString();
            String driverName = driverBusTableModel.getValueAt(row, 1).toString();
            String plateNumber = driverBusTableModel.getValueAt(row, 4).toString();

            int confirm = JOptionPane.showConfirmDialog(
                    this,
                    "선택한 [" + driverName + " (" + driverId + ")] 기사와 전담 차량 [" + plateNumber + "]을(를)\n" +
                            "DB에서 동시에 삭제하시겠습니까?",
                    "기사 및 차량 동시 삭제 확인",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE
            );

            if (confirm == JOptionPane.YES_OPTION) {
                try {
                    adminService.removeDriverAndBus(driverId);
                    refreshDriverBusTable();
                    onScheduleChanged();   // 삭제된 기사의 배정이 빠지므로 앱에도 알림
                    JOptionPane.showMessageDialog(this, "기사와 전담 차량이 동시에 삭제되었습니다.");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "삭제 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        return panel;
    }

    private void refreshDriverBusTable() {
        if (driverBusTableModel == null) return;
        try {
            adminService.loadDriverBusToTable(driverBusTableModel);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "기사/차량 목록 로드 실패: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    // 게시글 관리: 하드코딩 더미 데이터 → board_post 테이블 연동 (목록/상세/삭제)
    private JPanel createBoardPanel() {
        JPanel panel = createBasePanel("■ 게시글 관리");
        String[] cols = {"번호", "분류", "제목", "작성자", "작성일"};
        boardTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable table = new JTable(boardTableModel);
        boardTable = table;
        table.setRowHeight(30);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JTextArea detailArea = new JTextArea("게시글을 선택하면 상세 내용이 표시됩니다.");
        detailArea.setBorder(BorderFactory.createTitledBorder("상세 내용"));
        detailArea.setEditable(false);
        detailArea.setLineWrap(true);
        detailArea.setWrapStyleWord(true);

        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int row = table.getSelectedRow();
            if (row < 0 || row >= boardPosts.size()) {
                detailArea.setText("게시글을 선택하면 상세 내용이 표시됩니다.");
                return;
            }
            ShuttleDTO.PostInfo p = boardPosts.get(row);
            detailArea.setText("[" + ShuttleAdminService.toCategoryLabel(p.category) + "] " + p.title + "\n"
                    + "작성자: " + p.authorName + "   작성일: " + p.createdAt + "\n\n" + p.content);
            detailArea.setCaretPosition(0);
        });

        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, new JScrollPane(table), new JScrollPane(detailArea));
        splitPane.setDividerLocation(500);
        panel.add(splitPane, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton btnRefresh = new JButton("새로고침");
        JButton btnDelete = new JButton("선택 게시글 삭제");
        buttons.add(btnRefresh);
        buttons.add(btnDelete);
        lblBoardStatus = new JLabel("  앱에서 새 건의·분실물이 올라오면 자동으로 새로고침됩니다.");
        lblBoardStatus.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        JPanel bottomPanel = new JPanel(new BorderLayout());
        bottomPanel.add(lblBoardStatus, BorderLayout.WEST);
        bottomPanel.add(buttons, BorderLayout.EAST);
        panel.add(bottomPanel, BorderLayout.SOUTH);

        // 앱에서 새 글이 등록되면 바로 목록 갱신. 다른 화면을 보고 있으면 사이드바에 새 글 수 표시
        shuttleServer.addListener(new ShuttleServer.Listener() {
            @Override
            public void onLog(String line) {
            }

            @Override
            public void onStateChanged(boolean running, int clientCount) {
            }

            @Override
            public void onPostCreated(String category, String title) {
                SwingUtilities.invokeLater(() -> {
                    refreshBoardTable(true);
                    if (!panel.isShowing()) {
                        unseenPosts++;
                        updateBoardBadge();
                    }
                    lblBoardStatus.setText("  새 게시글: [" + ShuttleAdminService.toCategoryLabel(category) + "] " + title
                            + "  (" + java.time.LocalTime.now().withNano(0) + ")");
                    lblBoardStatus.setForeground(new Color(0, 110, 60));
                });
            }
        });
        // 그 밖의 변경(다른 관리자 창에서 삭제 등)도 보이도록, 화면을 보고 있을 때 30초마다 조용히 갱신
        new Timer(30_000, e -> {
            if (panel.isShowing()) refreshBoardTable(true);
        }).start();

        btnRefresh.addActionListener(e -> refreshBoardTable());
        btnDelete.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row < 0 || row >= boardPosts.size()) {
                JOptionPane.showMessageDialog(this, "삭제할 게시글을 먼저 선택하세요.");
                return;
            }
            ShuttleDTO.PostInfo p = boardPosts.get(row);
            int confirm = JOptionPane.showConfirmDialog(this,
                    "[" + p.title + "] 게시글을 삭제하시겠습니까?", "게시글 삭제 확인", JOptionPane.YES_NO_OPTION);
            if (confirm == JOptionPane.YES_OPTION) {
                try {
                    adminService.removePost(p.postId);
                    refreshBoardTable();
                    JOptionPane.showMessageDialog(this, "게시글이 삭제되었습니다.");
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "삭제 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
                }
            }
        });

        refreshBoardTable();
        return panel;
    }

    private void refreshBoardTable() {
        refreshBoardTable(false);
    }

    /** quiet = 자동 새로고침 (오류 창을 띄우지 않고, 보고 있던 글 선택을 유지) */
    private void refreshBoardTable(boolean quiet) {
        if (boardTableModel == null) return;
        int selectedId = -1;
        if (boardTable != null && boardTable.getSelectedRow() >= 0 && boardTable.getSelectedRow() < boardPosts.size()) {
            selectedId = boardPosts.get(boardTable.getSelectedRow()).postId;
        }
        try {
            boardPosts = adminService.loadPostsToTable(boardTableModel);
            for (int i = 0; i < boardPosts.size(); i++) {
                if (boardPosts.get(i).postId == selectedId) boardTable.setRowSelectionInterval(i, i);
            }
        } catch (Exception ex) {
            if (quiet) {
                if (lblBoardStatus != null) lblBoardStatus.setText("  게시글 목록을 불러오지 못했습니다: " + ex.getMessage());
                return;
            }
            boardPosts = new java.util.ArrayList<>();
            JOptionPane.showMessageDialog(this, "게시글 목록 로드 실패: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** 사이드바 [게시글 관리] 에 안 본 새 글 수 표시 */
    private void updateBoardBadge() {
        if (btnBoardMenu == null) return;
        btnBoardMenu.setText(unseenPosts > 0 ? "■ 게시글 관리  (새 글 " + unseenPosts + ")" : "■ 게시글 관리");
        btnBoardMenu.setForeground(unseenPosts > 0 ? new Color(255, 210, 80) : Color.WHITE);
    }

    // 학생 공지: 버튼만 있고 동작하지 않던 화면 → notice 테이블 연동 (즉시 등록 / 예약 등록)
    private JPanel createNoticeTimerPanel() {
        JPanel panel = createBasePanel("■ 학생 위주 공지 및 타이머 예약 발송");
        JPanel centerForm = new JPanel(new BorderLayout(10, 10));
        JPanel titleRow = new JPanel(new BorderLayout(5, 5));
        titleRow.add(new JLabel("공지 제목: "), BorderLayout.WEST);
        JTextField txtTitle = new JTextField();
        titleRow.add(txtTitle, BorderLayout.CENTER);

        JTextArea contentArea = new JTextArea();
        contentArea.setBorder(BorderFactory.createTitledBorder("공지 내용 입력"));
        contentArea.setLineWrap(true);
        contentArea.setWrapStyleWord(true);

        centerForm.add(titleRow, BorderLayout.NORTH);
        centerForm.add(new JScrollPane(contentArea), BorderLayout.CENTER);

        // 등록한 공지 목록: 발송 여부·예약 시각 확인, 잘못 보낸 공지·예약 취소는 삭제
        noticeTableModel = new DefaultTableModel(new String[]{"번호", "고정", "제목", "상태", "등록일"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable noticeTable = new JTable(noticeTableModel);
        noticeTable.setRowHeight(28);
        noticeTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        noticeTable.getColumnModel().getColumn(0).setMaxWidth(60);
        noticeTable.getColumnModel().getColumn(1).setMaxWidth(70);
        noticeTable.getColumnModel().getColumn(3).setPreferredWidth(150);
        noticeTable.getColumnModel().getColumn(3).setMaxWidth(200);
        noticeTable.getColumnModel().getColumn(4).setPreferredWidth(140);
        noticeTable.getColumnModel().getColumn(4).setMaxWidth(180);
        // 상단 고정 공지는 노란 배경
        noticeTable.setDefaultRenderer(Object.class, new javax.swing.table.DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object val, boolean isSel, boolean hasFocus, int row, int col) {
                Component c = super.getTableCellRendererComponent(tbl, val, isSel, hasFocus, row, col);
                if (!isSel) {
                    boolean pinned = row < noticeRows.size() && noticeRows.get(row).pinned;
                    c.setBackground(pinned ? new Color(255, 246, 214) : Color.WHITE);
                }
                return c;
            }
        });
        JTextArea noticeDetail = new JTextArea("공지를 선택하면 내용이 표시됩니다.");
        noticeDetail.setEditable(false);
        noticeDetail.setLineWrap(true);
        noticeDetail.setWrapStyleWord(true);
        noticeTable.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            int row = noticeTable.getSelectedRow();
            noticeDetail.setText(row < 0 || row >= noticeRows.size() ? "공지를 선택하면 내용이 표시됩니다."
                    : noticeRows.get(row).content);
            noticeDetail.setCaretPosition(0);
        });
        JSplitPane listSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                new JScrollPane(noticeTable), new JScrollPane(noticeDetail));
        listSplit.setResizeWeight(0.65);

        JButton btnNoticeRefresh = new JButton("새로고침");
        JButton btnNoticePin = new JButton("상단 고정 / 해제");
        JButton btnNoticeDelete = new JButton("선택 공지 삭제");
        JPanel listButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        listButtons.add(new JLabel("중요 공지는 [상단 고정]하면 앱 공지 목록 맨 위에 표시됩니다.  "));
        listButtons.add(btnNoticeRefresh);
        listButtons.add(btnNoticePin);
        listButtons.add(btnNoticeDelete);

        JPanel listPanel = new JPanel(new BorderLayout(0, 4));
        listPanel.setBorder(BorderFactory.createTitledBorder("등록한 공지 (예약 대기 포함)"));
        listPanel.add(listSplit, BorderLayout.CENTER);
        listPanel.add(listButtons, BorderLayout.SOUTH);

        btnNoticeRefresh.addActionListener(e -> refreshNoticeTable());
        btnNoticePin.addActionListener(e -> {
            int row = noticeTable.getSelectedRow();
            if (row < 0 || row >= noticeRows.size()) {
                JOptionPane.showMessageDialog(this, "고정하거나 해제할 공지를 먼저 선택하세요.");
                return;
            }
            BoardDAO.NoticeAdminRow n = noticeRows.get(row);
            boolean pin = !n.pinned;
            try {
                if (adminService.setNoticePinned(n.noticeId, pin) && n.sent) {
                    shuttleServer.notifyNoticeUpdated(n.noticeId, pin);   // 앱 공지 목록 바로 다시 정렬
                }
                refreshNoticeTable();
                for (int i = 0; i < noticeRows.size(); i++) {   // 옮겨진 줄을 다시 선택
                    if (noticeRows.get(i).noticeId == n.noticeId) noticeTable.setRowSelectionInterval(i, i);
                }
                JOptionPane.showMessageDialog(this, "[" + n.title + "] 공지를 "
                        + (pin ? "상단에 고정했습니다.\n앱 공지 목록 맨 위에 표시됩니다." : "고정 해제했습니다."));
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "고정 변경 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
            }
        });
        btnNoticeDelete.addActionListener(e -> {
            int row = noticeTable.getSelectedRow();
            if (row < 0 || row >= noticeRows.size()) {
                JOptionPane.showMessageDialog(this, "삭제할 공지를 먼저 선택하세요.");
                return;
            }
            BoardDAO.NoticeAdminRow n = noticeRows.get(row);
            String what = n.sent ? "이미 앱에 보낸 공지입니다. 삭제하면 앱 공지 목록에서도 사라집니다."
                    : "아직 보내지 않은 예약 공지입니다. 삭제하면 예약이 취소됩니다.";
            int confirm = JOptionPane.showConfirmDialog(this, "[" + n.title + "] 공지를 삭제하시겠습니까?\n" + what,
                    "공지 삭제 확인", JOptionPane.YES_NO_OPTION);
            if (confirm != JOptionPane.YES_OPTION) return;
            try {
                if (adminService.removeNotice(n.noticeId) && n.sent) shuttleServer.notifyNoticeDeleted(n.noticeId);
                refreshNoticeTable();
                JOptionPane.showMessageDialog(this, "공지가 삭제되었습니다.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "삭제 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
            }
        });

        JPanel timerPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JCheckBox chkPin = new JCheckBox("중요 공지 (상단 고정)");
        JCheckBox chkTimer = new JCheckBox("예약 발송 활성화");
        JTextField txtTime = new JTextField("08:00", 6);
        JButton btnNow = new JButton("즉시 공지 등록");
        JButton btnReserve = new JButton("예약 등록");
        txtTime.setEnabled(false);
        btnReserve.setEnabled(false);
        chkTimer.addActionListener(e -> {
            txtTime.setEnabled(chkTimer.isSelected());
            btnReserve.setEnabled(chkTimer.isSelected());
        });

        timerPanel.add(chkPin);
        timerPanel.add(chkTimer);
        timerPanel.add(new JLabel("발송 시간(HH:mm):"));
        timerPanel.add(txtTime);
        timerPanel.add(btnNow);
        timerPanel.add(btnReserve);
        centerForm.add(timerPanel, BorderLayout.SOUTH);

        JSplitPane formAndList = new JSplitPane(JSplitPane.VERTICAL_SPLIT, centerForm, listPanel);
        formAndList.setResizeWeight(0.45);
        formAndList.setBorder(null);
        panel.add(formAndList, BorderLayout.CENTER);
        refreshNoticeTable();

        btnNow.addActionListener(e -> {
            try {
                int noticeId = adminService.sendOrScheduleNotice(txtTitle.getText(), contentArea.getText(), false, null,
                        chkPin.isSelected());
                shuttleServer.pushNotice(noticeId);   // 접속 중인 앱에 바로 알림 (NOTICE_PUSH)
                JOptionPane.showMessageDialog(this, "공지가 즉시 등록되었습니다." + (chkPin.isSelected() ? " (상단 고정)" : ""));
                txtTitle.setText("");
                contentArea.setText("");
                chkPin.setSelected(false);
                refreshNoticeTable();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "공지 등록 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
            }
        });
        btnReserve.addActionListener(e -> {
            try {
                String time = txtTime.getText().trim();
                adminService.sendOrScheduleNotice(txtTitle.getText(), contentArea.getText(), true, time, chkPin.isSelected());
                // 서버가 1분마다 확인해 그 시각이 되면 앱에 알림. 이미 지난 시각이면 다음 날 같은 시각에 발송
                String hhmm = time.length() == 4 ? "0" + time : time;
                boolean tomorrow = java.time.LocalTime.parse(hhmm).isBefore(java.time.LocalTime.now());
                JOptionPane.showMessageDialog(this, "공지가 " + (tomorrow ? "내일 " : "오늘 ") + hhmm
                        + " 예약 발송으로 등록되었습니다.\n(앱 연동 서버가 실행 중이어야 그 시각에 앱에 알림이 갑니다.)");
                txtTitle.setText("");
                contentArea.setText("");
                chkPin.setSelected(false);
                refreshNoticeTable();
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "예약 등록 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
            }
        });
        return panel;
    }

    /** 공지 목록 다시 읽기 (예약 공지가 발송되면 상태가 "발송됨"으로 바뀜) */
    private void refreshNoticeTable() {
        if (noticeTableModel == null) return;
        try {
            noticeRows = adminService.getAllNoticesForAdmin();
            noticeTableModel.setRowCount(0);
            for (BoardDAO.NoticeAdminRow n : noticeRows) {
                String status = n.sent ? (n.scheduled ? "발송됨 (예약 " + n.scheduledTime + ")" : "발송됨")
                        : "예약 대기 · " + n.scheduledTime;
                noticeTableModel.addRow(new Object[]{n.noticeId, n.pinned ? "고정" : "", n.title, status, n.createdAt});
            }
        } catch (Exception ex) {
            noticeRows = new java.util.ArrayList<>();
            JOptionPane.showMessageDialog(this, "공지 목록 로드 실패: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    // 앱 연동 서버: 시작/중지, 이 PC 주소(시연 때 앱에서 입력할 서버 주소), 접속자 수, 통신 로그
    private JPanel createServerPanel() {
        JPanel panel = createBasePanel("■ 앱 연동 서버 (소켓)");

        JPanel top = new JPanel(new BorderLayout(10, 8));

        JPanel controlRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        JButton btnStart = new JButton("▶ 서버 시작");
        JButton btnStop = new JButton("■ 서버 중지");
        btnStart.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnStart.setBackground(new Color(46, 204, 113));
        btnStart.setForeground(Color.WHITE);
        btnStop.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnStop.setEnabled(false);

        JLabel lblStatus = new JLabel("상태: 중지됨");
        lblStatus.setFont(new Font("맑은 고딕", Font.BOLD, 14));
        JLabel lblClients = new JLabel("접속 중: 0명");
        lblClients.setFont(new Font("맑은 고딕", Font.PLAIN, 14));

        controlRow.add(btnStart);
        controlRow.add(btnStop);
        controlRow.add(Box.createHorizontalStrut(16));
        controlRow.add(lblStatus);
        controlRow.add(Box.createHorizontalStrut(16));
        controlRow.add(lblClients);

        // 기사는 자기 운행 앞뒤 30분에만 로그인 가능. 운행 시간이 아닐 때 테스트·시연하려면 체크 해제
        JCheckBox chkShiftLimit = new JCheckBox("기사 로그인 시간 제한 (운행 앞뒤 " + ShiftPolicy.MARGIN_MINUTES + "분)",
                shuttleServer.isShiftLimitEnabled());
        chkShiftLimit.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        chkShiftLimit.setToolTipText("해제하면 운행 시간과 상관없이 기사가 로그인할 수 있습니다 (테스트·시연용).");
        chkShiftLimit.addActionListener(e -> shuttleServer.setShiftLimitEnabled(chkShiftLimit.isSelected()));
        controlRow.add(Box.createHorizontalStrut(16));
        controlRow.add(chkShiftLimit);

        JLabel lblAddress = new JLabel("<html>포트 <b>" + ShuttleServer.PORT + "</b> · 이 PC 주소: <b>"
                + String.join(" / ", ShuttleServer.localIPv4Addresses()) + "</b><br>"
                + "<font color='#596579'>앱 홈 화면의 '선문대 셔틀' 제목을 길게 눌러 위 주소를 입력합니다. (같은 PC 의 에뮬레이터는 10.0.2.2)</font></html>");
        lblAddress.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        top.add(controlRow, BorderLayout.NORTH);
        top.add(lblAddress, BorderLayout.CENTER);

        JTextArea logArea = new JTextArea();
        logArea.setEditable(false);
        logArea.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        logArea.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        JScrollPane logScroll = new JScrollPane(logArea);
        logScroll.setBorder(BorderFactory.createTitledBorder("통신 로그"));

        JPanel center = new JPanel(new BorderLayout(0, 10));
        center.add(top, BorderLayout.NORTH);
        center.add(logScroll, BorderLayout.CENTER);
        panel.add(center, BorderLayout.CENTER);

        JButton btnClearLog = new JButton("로그 지우기");
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.add(btnClearLog);
        panel.add(bottom, BorderLayout.SOUTH);

        // 서버 스레드에서 오는 알림은 invokeLater 로 Swing 스레드에서 반영
        shuttleServer.addListener(new ShuttleServer.Listener() {
            @Override
            public void onLog(String line) {
                SwingUtilities.invokeLater(() -> {
                    logArea.append(line + "\n");
                    // 로그가 너무 길어지지 않도록 최근 1000줄만 유지
                    int excess = logArea.getLineCount() - 1000;
                    if (excess > 0) {
                        try {
                            logArea.replaceRange("", 0, logArea.getLineEndOffset(excess - 1));
                        } catch (javax.swing.text.BadLocationException ignored) {
                        }
                    }
                    logArea.setCaretPosition(logArea.getDocument().getLength());
                });
            }

            @Override
            public void onStateChanged(boolean running, int clientCount) {
                SwingUtilities.invokeLater(() -> {
                    lblStatus.setText(running ? "상태: 실행 중" : "상태: 중지됨");
                    lblStatus.setForeground(running ? new Color(39, 174, 96) : Color.DARK_GRAY);
                    lblClients.setText("접속 중: " + clientCount + "명");
                    btnStart.setEnabled(!running);
                    btnStop.setEnabled(running);
                });
            }
        });

        btnStart.addActionListener(e -> {
            try {
                shuttleServer.start();
            } catch (java.io.IOException ex) {
                JOptionPane.showMessageDialog(this,
                        "서버를 시작하지 못했습니다: " + ex.getMessage()
                                + "\n(포트 " + ShuttleServer.PORT + " 를 다른 프로그램이 쓰고 있는지 확인하세요.)",
                        "서버 오류", JOptionPane.ERROR_MESSAGE);
            }
        });
        btnStop.addActionListener(e -> shuttleServer.stop());
        btnClearLog.addActionListener(e -> logArea.setText(""));

        return panel;
    }

    // ------------------------------------------------------------------
    // 실시간 운행 현황: 오늘 기사 앱 보고 (현재 정거장, 탑승 인원, 상태, 앱 접속 여부)
    // ------------------------------------------------------------------

    private DefaultTableModel liveTableModel;
    private JLabel lblLiveSummary;

    private JPanel createLivePanel() {
        JPanel panel = createBasePanel("■ 실시간 운행 현황 (오늘 기사 앱 보고)");

        String[] cols = {"노선", "회차", "호차", "기사", "차량번호", "현재 정거장", "탑승 / 정원", "상태", "마지막 보고", "기사 앱"};
        liveTableModel = new DefaultTableModel(cols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable table = new JTable(liveTableModel);
        table.setRowHeight(32);
        table.getTableHeader().setFont(new Font("맑은 고딕", Font.BOLD, 13));
        table.setFont(new Font("맑은 고딕", Font.PLAIN, 13));
        int[] widths = {110, 50, 50, 70, 110, 170, 90, 120, 80, 70};
        for (int i = 0; i < widths.length; i++) table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        // 운행 중 = 초록, 보고 끊김 = 주황, 운행 완료 = 회색
        table.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable tbl, Object val, boolean isSel, boolean hasFocus, int row, int col) {
                Component c = super.getTableCellRendererComponent(tbl, val, isSel, hasFocus, row, col);
                if (!isSel) {
                    String status = String.valueOf(tbl.getValueAt(row, 7));
                    c.setBackground(status.startsWith("운행 중") ? new Color(232, 248, 238)
                            : status.startsWith("보고 끊김") ? new Color(255, 243, 224)
                            : status.startsWith("운행 완료") ? new Color(242, 243, 245) : Color.WHITE);
                }
                return c;
            }
        });
        panel.add(new JScrollPane(table), BorderLayout.CENTER);

        lblLiveSummary = new JLabel(" ");
        lblLiveSummary.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        JButton btnRefresh = new JButton("새로고침");
        btnRefresh.addActionListener(e -> refreshLiveTable());
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(lblLiveSummary, BorderLayout.WEST);
        JLabel hint = new JLabel("기사 앱에서 인원·정거장을 바꾸면 바로 반영 · 도착 예정 30분 뒤 자동 초기화 (15초마다 새로고침)  ");
        hint.setForeground(Color.DARK_GRAY);
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.add(hint);
        right.add(btnRefresh);
        bottom.add(right, BorderLayout.EAST);
        panel.add(bottom, BorderLayout.SOUTH);

        // 기사 보고가 들어오면 바로, 그 외에는 15초마다 (앱 접속 여부·보고 끊김 표시 갱신)
        shuttleServer.addListener(new ShuttleServer.Listener() {
            @Override
            public void onLog(String line) {
            }

            @Override
            public void onStateChanged(boolean running, int clientCount) {
                SwingUtilities.invokeLater(() -> refreshLiveTableIfVisible(panel));
            }

            @Override
            public void onBusStatus() {
                SwingUtilities.invokeLater(() -> refreshLiveTableIfVisible(panel));
            }
        });
        new Timer(15_000, e -> refreshLiveTableIfVisible(panel)).start();
        return panel;
    }

    private void refreshLiveTableIfVisible(JPanel panel) {
        if (panel.isShowing()) refreshLiveTable();
    }

    private void refreshLiveTable() {
        if (liveTableModel == null) return;
        try {
            java.time.LocalDateTime now = java.time.LocalDateTime.now();
            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            // 도착 예정 시각 + 30분이 지난 회차는 빠짐 (기사가 [운행 완료]를 안 눌러도 자동 초기화)
            List<ShuttleDTO.OperationReport> reports = adminService.getLiveReportList(java.time.LocalDate.now(), null);
            reports.sort((a, b) -> b.updatedAt.compareTo(a.updatedAt));   // 최근 보고가 위로
            liveTableModel.setRowCount(0);
            int running = 0, stale = 0, done = 0;
            for (ShuttleDTO.OperationReport r : reports) {
                long minutesAgo = java.time.Duration.between(java.time.LocalDateTime.parse(r.updatedAt, fmt), now).toMinutes();
                String status;
                if ("COMPLETED".equals(r.status)) {
                    status = "운행 완료";
                    done++;
                } else if (minutesAgo > 60) {
                    status = "보고 끊김 (" + minutesAgo + "분 전)";
                    stale++;
                } else {
                    status = "DELAYED".equals(r.status) ? "운행 중 (지연)" : "운행 중";
                    running++;
                }
                String line = r.routeName.contains("_") ? r.routeName.substring(0, r.routeName.indexOf('_')) : r.routeName;
                liveTableModel.addRow(new Object[]{
                        line, r.turnNumber + "회", r.vehicleSeq + "호차",
                        r.driverName != null ? r.driverName : "-",
                        r.plateNumber != null ? r.plateNumber : "-",
                        r.stationName != null ? r.stationName : "-",
                        r.passengers + (r.capacity != null ? " / " + r.capacity : ""),
                        status,
                        r.updatedAt.substring(11, 16),
                        shuttleServer.isDriverOnline(r.driverId) ? "접속 중" : "-"
                });
            }
            lblLiveSummary.setText(reports.isEmpty() ? "  지금 운행 중인 차량이 없습니다. (도착 예정 " + ShuttleDTO.OperationReport.RESET_AFTER_ARRIVAL_MIN + "분 뒤 자동 초기화)"
                    : "  운행 중 " + running + "대 · 운행 완료 " + done + "건" + (stale > 0 ? " · 보고 끊김 " + stale + "건" : "")
                    + "   (마지막 확인 " + now.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm:ss")) + ")");
        } catch (Exception ex) {
            lblLiveSummary.setText("  운행 현황을 불러오지 못했습니다: " + ex.getMessage());
        }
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
}