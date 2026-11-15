import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;

public class AdminDashboardFrame extends JFrame {

    private CardLayout cardLayout;
    private JPanel mainContentPanel;

    public AdminDashboardFrame() {
        setTitle("시스템 관리자 대시보드");
        setSize(1100, 700);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);
        setLayout(new BorderLayout());

        // 1. 상단 헤더 영역
        JPanel topHeader = new JPanel(new FlowLayout(FlowLayout.CENTER));
        topHeader.setBackground(new Color(30, 39, 46));
        topHeader.setBorder(BorderFactory.createEmptyBorder(10, 0, 10, 0));
        JLabel headerTitle = new JLabel("[ 시스템 관리자 대시보드 ]");
        headerTitle.setForeground(Color.WHITE);
        headerTitle.setFont(new Font("맑은 고딕", Font.BOLD, 20));
        topHeader.add(headerTitle);
        add(topHeader, BorderLayout.NORTH);

        // 2. 좌측 메뉴 사이드바 (LNAV)
        JPanel sidebar = new JPanel();
        sidebar.setLayout(new GridLayout(6, 1, 0, 8));
        sidebar.setPreferredSize(new Dimension(200, 0));
        sidebar.setBackground(new Color(47, 54, 64));
        sidebar.setBorder(BorderFactory.createEmptyBorder(15, 10, 15, 10));

        JButton btnDbSchedule = createSidebarButton("• DB / 시간표 관리");
        JButton btnUserDriver = createSidebarButton("• 기사 / 사용자 관리");
        JButton btnBusInfo = createSidebarButton("• 버스 노선 정보 관리");
        JButton btnBoard = createSidebarButton("• 게시글 관리");
        JButton btnNotice = createSidebarButton("• 학생 공지 (타이머)");

        sidebar.add(btnDbSchedule);
        sidebar.add(btnUserDriver);
        sidebar.add(btnBusInfo);
        sidebar.add(btnBoard);
        sidebar.add(btnNotice);
        add(sidebar, BorderLayout.WEST);

        // 3. 중앙 메인 작업 대시보드 (CardLayout으로 메뉴 전환)
        cardLayout = new CardLayout();
        mainContentPanel = new JPanel(cardLayout);

        mainContentPanel.add(createDbSchedulePanel(), "DB_SCHEDULE");
        mainContentPanel.add(createUserDriverPanel(), "USER_DRIVER");
        mainContentPanel.add(createBusInfoPanel(), "BUS_INFO");
        mainContentPanel.add(createBoardPanel(), "BOARD");
        mainContentPanel.add(createNoticeTimerPanel(), "NOTICE");

        add(mainContentPanel, BorderLayout.CENTER);

        // 메뉴 버튼 이벤트 연결
        btnDbSchedule.addActionListener(e -> cardLayout.show(mainContentPanel, "DB_SCHEDULE"));
        btnUserDriver.addActionListener(e -> cardLayout.show(mainContentPanel, "USER_DRIVER"));
        btnBusInfo.addActionListener(e -> cardLayout.show(mainContentPanel, "BUS_INFO"));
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

    // [화면 1] DB 및 시간표 데이터 관리 패널
    private JPanel createDbSchedulePanel() {
        JPanel panel = createBasePanel("■ DB 및 시간표 데이터 관리");
        String[] cols = {"교시/시간", "월 (MON)", "화 (TUE)", "수 (WED)", "목 (THU)", "금 (FRI)"};
        Object[][] data = {
                {"1교시 (08:00)", "A노선 (김기사)", "A노선 (김기사)", "B노선 (이기사)", "A노선 (김기사)", "A노선 (김기사)"},
                {"2교시 (09:00)", "B노선 (박기사)", "-", "A노선 (김기사)", "B노선 (박기사)", "-"}
        };
        JTable table = new JTable(new DefaultTableModel(data, cols));
        table.setRowHeight(40);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel formPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        formPanel.add(new JLabel("노선명:"));
        formPanel.add(new JTextField(10));
        formPanel.add(new JLabel("기사명:"));
        formPanel.add(new JTextField(10));
        formPanel.add(new JButton("추가"));
        formPanel.add(new JButton("수정"));
        formPanel.add(new JButton("삭제"));
        panel.add(formPanel, BorderLayout.SOUTH);

        return panel;
    }

    // [화면 2] 기사 및 사용자 관리 패널
    private JPanel createUserDriverPanel() {
        JPanel panel = createBasePanel("■ 버스기사 및 사용자 관리");
        String[] cols = {"ID", "이름", "구분(권한)", "연락처", "상태"};
        Object[][] data = {
                {"user01", "김철수", "버스기사", "010-1234-5678", "재직"},
                {"stu01", "이영희", "학생", "010-9876-5432", "정상"}
        };
        panel.add(new JScrollPane(new JTable(new DefaultTableModel(data, cols))), BorderLayout.CENTER);

        JPanel formPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        formPanel.add(new JLabel("이름:"));
        formPanel.add(new JTextField(8));
        formPanel.add(new JLabel("구분:"));
        formPanel.add(new JComboBox<>(new String[]{"버스기사", "학생"}));
        formPanel.add(new JButton("사용자 추가"));
        formPanel.add(new JButton("선택 제거"));
        panel.add(formPanel, BorderLayout.SOUTH);

        return panel;
    }

    // [화면 3] 버스 노선 정보 관리 패널
    private JPanel createBusInfoPanel() {
        JPanel panel = createBasePanel("■ 버스 및 노선 정보 관리");
        String[] cols = {"차량번호", "노선명", "정원", "운행상태"};
        Object[][] data = {
                {"12가 3456", "A노선 (정문-역)", "45인승", "운행중"},
                {"34나 7890", "B노선 (후문-터미널)", "45인승", "대기"}
        };
        panel.add(new JScrollPane(new JTable(new DefaultTableModel(data, cols))), BorderLayout.CENTER);

        JPanel formPanel = new JPanel(new FlowLayout(FlowLayout.LEFT));
        formPanel.add(new JLabel("차량번호:"));
        formPanel.add(new JTextField(10));
        formPanel.add(new JLabel("노선명:"));
        formPanel.add(new JTextField(12));
        formPanel.add(new JButton("버스 추가"));
        formPanel.add(new JButton("버스 삭제"));
        panel.add(formPanel, BorderLayout.SOUTH);

        return panel;
    }

    // [화면 4] 게시글 관리 패널
    private JPanel createBoardPanel() {
        JPanel panel = createBasePanel("■ 게시글 관리");
        String[] cols = {"Num", "Title", "Author", "Date"};
        Object[][] data = {
                {"1", "셔틀버스 시간 문의합니다", "학생A", "2026-11-14"},
                {"2", "분실물 습득 안내", "김기사", "2026-11-15"}
        };
        JTable table = new JTable(new DefaultTableModel(data, cols));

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

    // [화면 5] 학생 위주 공지 및 타이머 예약 패널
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
        title.setFont(new Font("맑은 고딕", Font.BOLD, 16));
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