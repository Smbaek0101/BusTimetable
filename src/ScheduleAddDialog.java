import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ScheduleAddDialog extends JDialog {

    private final ShuttleAdminService adminService;
    private final String dayType;
    private final String route;
    private final Runnable onSuccessCallback;

    private JSpinner spnTurnNumber;
    private JComboBox<String> cmbDayRule;
    private JCheckBox chkStudentHall;
    private JSpinner spnBusCount;
    private JComboBox<String> cmbDriver;
    private JTextField txtSpecialNote;
    private final Map<String, JTextField> stationFieldMap = new LinkedHashMap<>();

    public ScheduleAddDialog(Frame owner, ShuttleAdminService adminService,
                             String dayType, String route, Runnable onSuccessCallback) {
        super(owner, "신규 시간표 추가 - [" + dayType + " / " + route + "]", true);
        this.adminService = adminService;
        this.dayType = dayType;
        this.route = route;
        this.onSuccessCallback = onSuccessCallback;

        initUI();
        pack();
        setMinimumSize(new Dimension(470, 520));
        setLocationRelativeTo(owner);
    }

    private void initUI() {
        setLayout(new BorderLayout(10, 10));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(15, 18, 15, 18));

        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(new Color(47, 54, 64));
        headerPanel.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        JLabel lblHeader = new JLabel("+ [" + dayType + " - " + route + "] 신규 배차 등록");
        lblHeader.setFont(new Font("맑은 고딕", Font.BOLD, 15));
        lblHeader.setForeground(Color.WHITE);
        headerPanel.add(lblHeader, BorderLayout.WEST);
        add(headerPanel, BorderLayout.NORTH);

        JPanel formPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;

        if ("주말".equals(dayType)) {
            cmbDayRule = new JComboBox<>(new String[]{"토", "일"});
        } else {
            cmbDayRule = new JComboBox<>(new String[]{"월~금", "월~목"});
        }

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35;
        formPanel.add(new JLabel("회차 순번:"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.65;
        spnTurnNumber = new JSpinner(new SpinnerNumberModel(fetchNextTurn(), 1, 200, 1));
        formPanel.add(spnTurnNumber, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 요일:"), gbc);
        gbc.gridx = 1;
        // 토요일/일요일은 서로 다른 노선이므로 선택이 바뀌면 해당 노선 기준으로 다음 순번 재계산
        cmbDayRule.addActionListener(e -> spnTurnNumber.setValue(fetchNextTurn()));
        formPanel.add(cmbDayRule, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("학생회관 승차:"), gbc);
        gbc.gridx = 1;
        chkStudentHall = new JCheckBox("승차 가능 (13:30~15:30 / 19:30~막차)");
        formPanel.add(chkStudentHall, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 대수:"), gbc);
        gbc.gridx = 1;
        spnBusCount = new JSpinner(new SpinnerNumberModel(1, 1, 5, 1));
        formPanel.add(spnBusCount, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("담당 기사 (전담차량):"), gbc);
        gbc.gridx = 1;
        cmbDriver = new JComboBox<>();
        cmbDriver.addItem("미배정");
        try {
            for (ShuttleDTO.DriverBusInfo item : adminService.getAllDriverBusPairs()) {
                String plate = (item.plateNumber != null) ? item.plateNumber : "차량미배정";
                cmbDriver.addItem(item.driverId + " - " + item.name + " (" + plate + ")");
            }
        } catch (Exception ignored) {}
        formPanel.add(cmbDriver, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 특이사항:"), gbc);
        gbc.gridx = 1;
        txtSpecialNote = new JTextField();
        txtSpecialNote.setToolTipText("예: 금(X), 중간노선 전용, 월~화 2대 운행");
        formPanel.add(txtSpecialNote, gbc);
        row++;

        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        formPanel.add(new JSeparator(), gbc);
        row++;

        JLabel lblGuide = new JLabel("<html><font color='#2980b9'>※ 정거장별 입력 규칙: <b>08:30</b> (정시), <b>X</b> (미정차), <b>경유</b>, <b>5~10분</b> (탄력)</font></html>");
        lblGuide.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        formPanel.add(lblGuide, gbc);
        gbc.gridwidth = 1;
        row++;

        try {
            List<String> stations = adminService.getStationsForRoute(dayType, route);
            for (String st : stations) {
                gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35;
                formPanel.add(new JLabel(st + ":"), gbc);

                gbc.gridx = 1; gbc.weightx = 0.65;
                JTextField txtTime = new JTextField("X");
                stationFieldMap.put(st, txtTime);
                formPanel.add(txtTime, gbc);
                row++;
            }
        } catch (Exception ex) {
            gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
            formPanel.add(new JLabel("정거장 로드 실패: " + ex.getMessage()), gbc);
        }

        add(new JScrollPane(formPanel), BorderLayout.CENTER);

        JPanel btnPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 5));
        JButton btnSave = new JButton("등록하기");
        JButton btnCancel = new JButton("취소");

        btnSave.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnSave.setBackground(new Color(46, 204, 113));
        btnSave.setForeground(Color.WHITE);
        btnSave.setFocusPainted(false);

        btnCancel.setFont(new Font("맑은 고딕", Font.PLAIN, 13));

        btnSave.addActionListener(e -> handleSave());
        btnCancel.addActionListener(e -> dispose());

        btnPanel.add(btnSave);
        btnPanel.add(btnCancel);
        add(btnPanel, BorderLayout.SOUTH);
    }

    private int fetchNextTurn() {
        try {
            return adminService.getNextTurnNumber(dayType, route, (String) cmbDayRule.getSelectedItem());
        } catch (Exception ex) {
            return 1;
        }
    }

    private void handleSave() {
        try {
            int turnNumber = (Integer) spnTurnNumber.getValue();
            String dayRule = (String) cmbDayRule.getSelectedItem();
            boolean allowStudentHall = chkStudentHall.isSelected();
            int busCount = (Integer) spnBusCount.getValue();
            String note = txtSpecialNote.getText().trim();

            String selectedDriver = (cmbDriver != null) ? (String) cmbDriver.getSelectedItem() : null;
            String driverId = (selectedDriver != null && selectedDriver.contains(" - "))
                    ? selectedDriver.split(" - ")[0].trim()
                    : null;

            Map<String, String> stationInputs = new LinkedHashMap<>();
            for (Map.Entry<String, JTextField> entry : stationFieldMap.entrySet()) {
                stationInputs.put(entry.getKey(), entry.getValue().getText().trim());
            }

            int dispatchId = adminService.addScheduleDispatch(
                    dayType, route, turnNumber, dayRule,
                    stationInputs, allowStudentHall, busCount, note
            );

            String message = "신규 시간표가 DB에 등록되었습니다.";
            if (driverId != null) {
                // [기사 배정] 과 같은 규칙: 같은 요일·시간대에 이 기사가 맡은 다른 운행이 있으면 먼저 확인
                java.util.List<String> conflicts = adminService.findAssignConflicts(driverId, dispatchId, null);
                boolean assign = true;
                if (!conflicts.isEmpty()) {
                    int answer = JOptionPane.showConfirmDialog(this,
                            "선택한 기사(" + driverId + ")가 같은 시간대에 이미 다른 운행을 맡고 있습니다.\n\n"
                                    + String.join("\n", conflicts) + "\n\n그래도 이 기사로 배정하시겠습니까?",
                            "기사 시간 겹침", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                    assign = answer == JOptionPane.YES_OPTION;
                }
                if (assign) {
                    adminService.assignDriver(dispatchId, driverId, 1);
                } else {
                    message += "\n담당 기사는 배정하지 않았습니다. 표에서 회차를 고른 뒤 [기사 배정]으로 지정하세요.";
                }
            }
            JOptionPane.showMessageDialog(this, message);
            if (onSuccessCallback != null) {
                onSuccessCallback.run();
            }
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "등록 오류: " + ex.getMessage(), "입력/DB 오류", JOptionPane.ERROR_MESSAGE);
        }
    }
}