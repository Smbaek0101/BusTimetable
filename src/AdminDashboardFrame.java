import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

public class AdminDashboardFrame extends JFrame {

    private CardLayout cardLayout;
    private JPanel mainContentPanel;

    private DefaultTableModel scheduleTableModel;
    private JLabel lblCurrentFilter;

    // 선택된 필터 상태
    private String selectedDayType = "주중";
    private String selectedRoute = "천안역";
    private String selectedDirection = "전체";       // "전체", "등교", "하교"
    private String selectedSpecificDay = "전체요일"; // 주중: 전체요일, 월~금 / 주말: 전체요일, 토, 일
    private String selectedSortBy = "순번순";        // "순번순", "출발시간순", "요일별"

    // 셔틀 DB 사용 및 관리
    private final ShuttleAdminService adminService = new ShuttleAdminService();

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
        btnDbSchedule.addActionListener(e -> {
            refreshScheduleTable();
            cardLayout.show(mainContentPanel, "DB_SCHEDULE");
        });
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
    // [화면 1] 시간표 관리 패널 (테이블 직접 수정 불가 -> 선택 수정 팝업 방식)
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

        JPanel toolbarPanel = new JPanel(new GridLayout(2, 1, 0, 6));
        toolbarPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 1, 0, Color.LIGHT_GRAY),
                BorderFactory.createEmptyBorder(8, 0, 8, 0)
        ));

        // [1번째 줄] 주중/주말, 전체/등교/하교, 4개 노선 필터 버튼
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

        JButton btnRouteCheonan = createFilterBtn("🚌 천안역", true);
        JButton btnRouteAsan = createFilterBtn("🚌 천안아산역", false);
        JButton btnRouteTerminal = createFilterBtn("🚌 천안터미널", false);
        JButton btnRouteOnesen = createFilterBtn("🚌 온양온천", false);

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

        // [2번째 줄] 좌측: 정렬 기준 & 요일 필터 | 우측: 기사 배정, 추가, 선택 수정, 선택 삭제 버튼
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
        JButton btnAssignDriver = new JButton("👤 기사 배정");
        JButton btnAddRow = new JButton("⊕ 추가");
        JButton btnEditRow = new JButton("✏️ 선택 수정");
        JButton btnDeleteRow = new JButton("선택 삭제");

        btnAssignDriver.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnAssignDriver.setBackground(new Color(52, 152, 219));
        btnAssignDriver.setForeground(Color.WHITE);

        btnAddRow.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnAddRow.setBackground(new Color(46, 204, 113));
        btnAddRow.setForeground(Color.WHITE);

        btnEditRow.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        btnEditRow.setBackground(new Color(243, 156, 18));
        btnEditRow.setForeground(Color.WHITE);

        actionButtonsPanel.add(btnAssignDriver);
        actionButtonsPanel.add(btnAddRow);
        actionButtonsPanel.add(btnEditRow);
        actionButtonsPanel.add(btnDeleteRow);

        secondRowPanel.add(sortFilterPanel, BorderLayout.WEST);
        secondRowPanel.add(actionButtonsPanel, BorderLayout.EAST);

        toolbarPanel.add(filterButtonsPanel);
        toolbarPanel.add(secondRowPanel);
        topWrapper.add(toolbarPanel, BorderLayout.CENTER);

        panel.add(topWrapper, BorderLayout.NORTH);

        // 시간표 테이블을 읽기 전용(직접 수정 불가)으로 생성
        scheduleTableModel = new DefaultTableModel() {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable scheduleTable = new JTable(scheduleTableModel);
        scheduleTable.setRowHeight(35);
        scheduleTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        scheduleTable.getTableHeader().setFont(new Font("맑은 고딕", Font.BOLD, 13));
        scheduleTable.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        refreshScheduleTable();

        panel.add(new JScrollPane(scheduleTable), BorderLayout.CENTER);

        // 필터 버튼 이벤트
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

        // [👤 기사 배정] 버튼 클릭 이벤트 (1:1 연결된 전담 버스 자동 매핑)
        btnAssignDriver.addActionListener(e -> {
            int selectedRow = scheduleTable.getSelectedRow();
            if (selectedRow == -1 || scheduleTableModel.getColumnCount() <= 1) {
                JOptionPane.showMessageDialog(this, "기사를 배정할 시간표 행을 먼저 선택하세요.");
                return;
            }

            int colCount = scheduleTableModel.getColumnCount();
            int dispatchId = Integer.parseInt(scheduleTableModel.getValueAt(selectedRow, 0).toString());
            String turnText = scheduleTableModel.getValueAt(selectedRow, 2).toString();
            String busCountText = scheduleTableModel.getValueAt(selectedRow, colCount - 3).toString();
            int busCount = busCountText.contains("2") ? 2 : 1;

            try {
                List<ShuttleDTO.DriverInfo> drivers = adminService.getAllDrivers();
                if (drivers.isEmpty()) {
                    JOptionPane.showMessageDialog(this, "등록된 버스기사가 없습니다. [버스 / 기사 통합 관리] 탭에서 먼저 등록하세요.");
                    return;
                }

                JComboBox<String> driverCombo = new JComboBox<>();
                driverCombo.addItem("미배정 (배정 해제)");
                for (ShuttleDTO.DriverInfo d : drivers) {
                    String busTag = (d.assignedPlateNumber != null)
                            ? "전담차량: " + d.assignedPlateNumber
                            : "전담차량 미연결";
                    driverCombo.addItem(d.driverId + " - " + d.name + " [" + busTag + "]");
                }

                JComboBox<String> seqCombo = new JComboBox<>(busCount == 2 ? new String[]{"1호차", "2호차"} : new String[]{"1호차"});

                JPanel dialogPanel = new JPanel(new GridLayout(3, 2, 8, 8));
                dialogPanel.add(new JLabel("선택 회차:"));
                dialogPanel.add(new JLabel(turnText + " (ID: " + dispatchId + ")"));
                dialogPanel.add(new JLabel("배정 차량 순번:"));
                dialogPanel.add(seqCombo);
                dialogPanel.add(new JLabel("담당 버스기사 (1:1 차량):"));
                dialogPanel.add(driverCombo);

                int result = JOptionPane.showConfirmDialog(
                        this, dialogPanel, "버스기사 배정", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
                );

                if (result == JOptionPane.OK_OPTION) {
                    String picked = (String) driverCombo.getSelectedItem();
                    String driverId = (picked != null && picked.contains(" - ")) ? picked.split(" - ")[0].trim() : null;
                    int vehicleSeq = seqCombo.getSelectedIndex() + 1;

                    adminService.assignDriver(dispatchId, driverId, vehicleSeq);
                    JOptionPane.showMessageDialog(this, "기사 및 1:1 전담 버스 배정이 완료되었습니다.");
                    refreshScheduleTable();
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "기사 배정 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
            }
        });

        // [⊕ 추가] 버튼: 신규 배차 입력 팝업창 출력
        btnAddRow.addActionListener(e -> {
            if (selectedRoute.contains("온양") && !"주중".equals(selectedDayType)) {
                JOptionPane.showMessageDialog(this, "온양온천역 노선은 주중(평일)에만 추가할 수 있습니다.");
                return;
            }
            ScheduleAddDialog dialog = new ScheduleAddDialog(
                    this, adminService, selectedDayType, selectedRoute, this::refreshScheduleTable
            );
            dialog.setVisible(true);
        });

        // [✏️ 선택 수정] 버튼: 선택한 행의 전체 데이터를 불러와 수정 팝업창 출력
        btnEditRow.addActionListener(e -> {
            int selectedRow = scheduleTable.getSelectedRow();
            if (selectedRow == -1 || scheduleTableModel.getColumnCount() <= 1) {
                JOptionPane.showMessageDialog(this, "수정할 시간표 행을 먼저 선택하세요.");
                return;
            }

            try {
                int dispatchId = Integer.parseInt(scheduleTableModel.getValueAt(selectedRow, 0).toString());
                ShuttleDTO.ScheduleRow fullRowData = adminService.getScheduleById(dispatchId);

                ScheduleAddDialog editDialog = new ScheduleAddDialog(
                        this, adminService, selectedDayType, selectedRoute, fullRowData, this::refreshScheduleTable
                );
                editDialog.setVisible(true);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "수정 창 로드 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
            }
        });

        // [선택 삭제] 버튼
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
                    "선택한 [" + turnText + " (ID: " + dispatchId + ")] 시간표를 DB에서 삭제하시겠습니까?\n(삭제 후 ID와 순번이 자동으로 재정렬됩니다.)",
                    "삭제 확인",
                    JOptionPane.YES_NO_OPTION
            );

            if (confirm == JOptionPane.YES_OPTION) {
                try {
                    adminService.deleteScheduleRow(dispatchId);
                    JOptionPane.showMessageDialog(this, "삭제 및 ID/순번 재정렬이 완료되었습니다.");
                    refreshScheduleTable();
                } catch (Exception ex) {
                    JOptionPane.showMessageDialog(this, "삭제 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
                }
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

    private void refreshScheduleTable() {
        try {
            adminService.loadScheduleToTable(
                    scheduleTableModel, selectedDayType, selectedRoute,
                    selectedDirection, selectedSpecificDay, selectedSortBy
            );
            lblCurrentFilter.setText("[" + selectedDayType + " / " + selectedRoute + " / " + selectedDirection +
                    " / " + selectedSpecificDay + " / " + selectedSortBy + "]");
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "시간표 로드 오류: " + ex.getMessage(), "DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    // =========================================================================
    // [화면 2] 버스기사 관리 & 버스 1:1 전담 연결 통합 탭
    // =========================================================================
    private JPanel createBusAndDriverPanel() {
        JPanel panel = createBasePanel("■ 버스기사 및 버스 1:1 전담 연결 관리");

        // --- [좌측] 버스기사 관리 패널 ---
        JPanel driverPanel = new JPanel(new BorderLayout(5, 8));
        driverPanel.setBorder(BorderFactory.createTitledBorder("1. 버스기사 관리 (추가 / 제거)"));

        String[] driverCols = {"기사 ID", "이름", "연락처", "1:1 연결 차량"};
        DefaultTableModel driverModel = new DefaultTableModel(driverCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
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

        // --- [우측] 버스 및 전담 기사(1:1) 관리 패널 ---
        JPanel busPanel = new JPanel(new BorderLayout(5, 8));
        busPanel.setBorder(BorderFactory.createTitledBorder("2. 버스 차량 및 전담 기사 1:1 연결 관리"));

        String[] busCols = {"버스 ID", "차량번호", "정원", "전담 기사 (1:1)"};
        DefaultTableModel busModel = new DefaultTableModel(busCols, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable busTable = new JTable(busModel);
        busTable.setRowHeight(30);
        busPanel.add(new JScrollPane(busTable), BorderLayout.CENTER);

        JPanel busBottom = new JPanel(new GridLayout(2, 1, 0, 2));

        JPanel busInputRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2));
        JTextField txtBusNum = new JTextField(8);
        JTextField txtBusCap = new JTextField("45", 3);
        JComboBox<String> cmbUnassignedDriver = new JComboBox<>();
        busInputRow.add(new JLabel("차량번호:"));
        busInputRow.add(txtBusNum);
        busInputRow.add(new JLabel("정원:"));
        busInputRow.add(txtBusCap);
        busInputRow.add(new JLabel("전담기사:"));
        busInputRow.add(cmbUnassignedDriver);

        JPanel busBtnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 2));
        JButton btnAddBus = new JButton("버스 추가");
        JButton btnLinkDriver = new JButton("1:1 기사 연결/변경");
        JButton btnDelBus = new JButton("버스 삭제");
        btnLinkDriver.setBackground(new Color(52, 152, 219));
        btnLinkDriver.setForeground(Color.WHITE);

        busBtnRow.add(btnAddBus);
        busBtnRow.add(btnLinkDriver);
        busBtnRow.add(btnDelBus);

        busBottom.add(busInputRow);
        busBottom.add(busBtnRow);
        busPanel.add(busBottom, BorderLayout.SOUTH);

        Runnable reloadBusAndDriverData = () -> {
            try {
                adminService.loadDriversToTable(driverModel);
                adminService.loadBusesToTable(busModel);

                cmbUnassignedDriver.removeAllItems();
                cmbUnassignedDriver.addItem("미배정");
                for (ShuttleDTO.DriverInfo d : adminService.getUnassignedDrivers()) {
                    cmbUnassignedDriver.addItem(d.driverId + " - " + d.name);
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "버스/기사 데이터 로드 실패: " + ex.getMessage());
            }
        };

        reloadBusAndDriverData.run();

        btnAddDriver.addActionListener(e -> {
            try {
                adminService.registerDriver(
                        txtDriverId.getText(),
                        txtDriverName.getText(),
                        txtDriverPhone.getText()
                );
                txtDriverId.setText("");
                txtDriverName.setText("");
                txtDriverPhone.setText("");
                reloadBusAndDriverData.run();
                JOptionPane.showMessageDialog(this, "기사가 등록되었습니다.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "기사 등록 실패: " + ex.getMessage());
            }
        });

        btnDelDriver.addActionListener(e -> {
            int row = driverTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(this, "삭제할 기사를 선택하세요.");
                return;
            }
            try {
                String driverId = driverModel.getValueAt(row, 0).toString();
                adminService.removeDriver(driverId);
                reloadBusAndDriverData.run();
                JOptionPane.showMessageDialog(this, "기사가 삭제되었습니다. (연결되었던 차량은 미배정 상태로 전환됩니다.)");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "기사 삭제 실패: " + ex.getMessage());
            }
        });

        btnAddBus.addActionListener(e -> {
            try {
                int cap = Integer.parseInt(txtBusCap.getText().trim());
                String picked = (String) cmbUnassignedDriver.getSelectedItem();
                String driverId = (picked != null && picked.contains(" - ")) ? picked.split(" - ")[0].trim() : null;

                adminService.registerBus(txtBusNum.getText(), cap, driverId);
                txtBusNum.setText("");
                txtBusCap.setText("45");
                reloadBusAndDriverData.run();
                JOptionPane.showMessageDialog(this, "버스가 등록되었습니다.");
            } catch (NumberFormatException nfe) {
                JOptionPane.showMessageDialog(this, "좌석 정원은 숫자로 입력하세요.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "버스 등록 실패: " + ex.getMessage());
            }
        });

        btnLinkDriver.addActionListener(e -> {
            int row = busTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(this, "전담 기사를 연결하거나 변경할 버스를 먼저 선택하세요.");
                return;
            }

            int busId = Integer.parseInt(busModel.getValueAt(row, 0).toString());
            String plateNumber = busModel.getValueAt(row, 1).toString();
            String currentDriver = busModel.getValueAt(row, 3).toString();

            try {
                List<ShuttleDTO.DriverInfo> unassigned = adminService.getUnassignedDrivers();
                JComboBox<String> selectCombo = new JComboBox<>();
                selectCombo.addItem("미배정 (1:1 연결 해제)");
                for (ShuttleDTO.DriverInfo d : unassigned) {
                    selectCombo.addItem(d.driverId + " - " + d.name + " (" + d.phone + ")");
                }

                JPanel p = new JPanel(new GridLayout(3, 2, 8, 8));
                p.add(new JLabel("선택 차량:"));
                p.add(new JLabel(plateNumber + " (ID: " + busId + ")"));
                p.add(new JLabel("현재 전담 기사:"));
                p.add(new JLabel(currentDriver));
                p.add(new JLabel("새 전담 기사 (미배정 목록):"));
                p.add(selectCombo);

                int res = JOptionPane.showConfirmDialog(
                        this, p, "버스 ↔ 기사 1:1 전담 연결", JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE
                );
                if (res == JOptionPane.OK_OPTION) {
                    String picked = (String) selectCombo.getSelectedItem();
                    String newDriverId = (picked != null && picked.contains(" - ")) ? picked.split(" - ")[0].trim() : null;
                    adminService.assignDriverToBus(busId, newDriverId);
                    reloadBusAndDriverData.run();
                    JOptionPane.showMessageDialog(this, "1:1 전담 기사 연결이 반영되었습니다.");
                }
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "연결 변경 실패: " + ex.getMessage());
            }
        });

        btnDelBus.addActionListener(e -> {
            int row = busTable.getSelectedRow();
            if (row == -1) {
                JOptionPane.showMessageDialog(this, "삭제할 버스를 선택하세요.");
                return;
            }
            try {
                int busId = Integer.parseInt(busModel.getValueAt(row, 0).toString());
                adminService.removeBus(busId);
                reloadBusAndDriverData.run();
                JOptionPane.showMessageDialog(this, "버스가 삭제되었습니다.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "버스 삭제 실패 (이미 시간표 배차에 투입된 차량일 수 있습니다): " + ex.getMessage());
            }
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
}