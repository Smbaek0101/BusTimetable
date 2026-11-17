import javax.swing.*;
import java.awt.*;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ScheduleAddDialog extends JDialog {
    private final ShuttleAdminService adminService;
    private final String dayType;
    private final String route;
    private final ShuttleDTO.ScheduleRow editTarget; // null이면 신규 등록, 값이 있으면 기존 회차 수정
    private final Runnable onSuccessCallback;

    private JTextField txtTurnNumber;
    private JComboBox<String> cmbDayRule;
    private final Map<String, JTextField> stationFieldMap = new LinkedHashMap<>();
    private JCheckBox chkStudentHall;
    private JComboBox<String> cmbBusCount;
    private JComboBox<String> cmbDriver;
    private JTextField txtSpecialNote;

    // [신규 등록용 생성자]
    public ScheduleAddDialog(JFrame parent, ShuttleAdminService adminService,
                             String dayType, String route, Runnable onSuccessCallback) {
        this(parent, adminService, dayType, route, null, onSuccessCallback);
    }

    // [수정 겸용 생성자]
    public ScheduleAddDialog(JFrame parent, ShuttleAdminService adminService,
                             String dayType, String route,
                             ShuttleDTO.ScheduleRow editTarget, Runnable onSuccessCallback) {
        super(parent, editTarget == null ? "신규 배차 시간표 추가" : "기존 배차 시간표 수정", true);
        this.adminService = adminService;
        this.dayType = dayType;
        this.route = route;
        this.editTarget = editTarget;
        this.onSuccessCallback = onSuccessCallback;

        setSize(480, 610);
        setLocationRelativeTo(parent);
        setLayout(new BorderLayout(10, 10));

        initUI();
    }

    private void initUI() {
        boolean isEdit = (editTarget != null);

        // 1. 상단 안내 헤더
        JPanel headerPanel = new JPanel(new BorderLayout());
        headerPanel.setBackground(isEdit ? new Color(41, 128, 185) : new Color(47, 54, 64));
        headerPanel.setBorder(BorderFactory.createEmptyBorder(12, 15, 12, 15));

        String titleText = isEdit
                ? "[" + dayType + " / " + route + "] 시간표 수정 (ID: " + editTarget.dispatchId + ")"
                : "[" + dayType + " / " + route + "] 신규 시간표 등록";
        JLabel lblTitle = new JLabel(titleText);
        lblTitle.setForeground(Color.WHITE);
        lblTitle.setFont(new Font("맑은 고딕", Font.BOLD, 16));
        headerPanel.add(lblTitle, BorderLayout.CENTER);
        add(headerPanel, BorderLayout.NORTH);

        // 2. 중앙 입력 폼
        JPanel formPanel = new JPanel(new GridBagLayout());
        formPanel.setBorder(BorderFactory.createEmptyBorder(10, 18, 10, 18));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 5, 6, 5);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        int row = 0;

        // 운행 요일 규칙 세팅
        if ("주중".equals(dayType)) {
            cmbDayRule = new JComboBox<>(new String[]{"월~금", "월~목"});
        } else {
            cmbDayRule = new JComboBox<>(new String[]{"토", "일"});
        }

        if (isEdit && editTarget.dayInfo != null) {
            cmbDayRule.setSelectedItem(editTarget.dayInfo);
        }

        // 순번 세팅 (수정 모드면 기존 순번, 신규 모드면 다음 순번 자동 추천)
        int initialTurn = 1;
        if (isEdit) {
            initialTurn = editTarget.turnNumber;
        } else {
            try {
                String initTargetDay = "주말".equals(dayType) ? (String) cmbDayRule.getSelectedItem() : dayType;
                initialTurn = adminService.getNextTurnNumber(initTargetDay, route);
            } catch (Exception ignored) {}
        }

        gbc.gridx = 0; gbc.gridy = row; gbc.weightx = 0.35;
        formPanel.add(new JLabel("운행 순번 (회차):"), gbc);
        gbc.gridx = 1; gbc.weightx = 0.65;
        txtTurnNumber = new JTextField(String.valueOf(initialTurn));
        formPanel.add(txtTurnNumber, gbc);
        row++;

        // 운행 요일 콤보박스
        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 요일:"), gbc);
        gbc.gridx = 1;
        cmbDayRule.addActionListener(e -> {
            if (!isEdit && "주말".equals(dayType)) {
                try {
                    String pickedRule = (String) cmbDayRule.getSelectedItem();
                    txtTurnNumber.setText(String.valueOf(adminService.getNextTurnNumber(pickedRule, route)));
                } catch (Exception ignored) {}
            }
        });
        formPanel.add(cmbDayRule, gbc);
        row++;

        // 입력 가이드
        gbc.gridx = 0; gbc.gridy = row; gbc.gridwidth = 2;
        JLabel guideLabel = new JLabel("※ 정거장 입력 예시: 08:30 / X (미정차) / 경유 / 5~10분");
        guideLabel.setForeground(new Color(41, 128, 185));
        guideLabel.setFont(new Font("맑은 고딕", Font.BOLD, 12));
        formPanel.add(guideLabel, gbc);
        gbc.gridwidth = 1;
        row++;

        // 노선별 정거장 동적 입력 필드 생성 (수정 모드일 경우 기존 시각 자동 채움)
        try {
            List<String> stations = isEdit
                    ? List.copyOf(editTarget.stationTimes.keySet())
                    : adminService.getStationsForRoute(dayType, route);

            for (String st : stations) {
                gbc.gridx = 0; gbc.gridy = row;
                formPanel.add(new JLabel(st + ":"), gbc);

                gbc.gridx = 1;
                JTextField tf = new JTextField();
                tf.setToolTipText("예: 08:30, X, 경유, 5~10분");
                if (isEdit && editTarget.stationTimes.containsKey(st)) {
                    tf.setText(editTarget.stationTimes.get(st));
                }
                formPanel.add(tf, gbc);
                stationFieldMap.put(st, tf);
                row++;
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "정거장 목록 로드 오류: " + ex.getMessage());
        }

        // 학생회관 승차 여부
        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("학생회관 승차:"), gbc);
        gbc.gridx = 1;
        chkStudentHall = new JCheckBox("승차 가능 (13:30~15:30 / 19:30~막차)");
        if (isEdit) {
            chkStudentHall.setSelected(editTarget.allowStudentHall);
        }
        formPanel.add(chkStudentHall, gbc);
        row++;

        // 운행 대수
        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 대수:"), gbc);
        gbc.gridx = 1;
        cmbBusCount = new JComboBox<>(new String[]{"1대", "2대"});
        if (isEdit) {
            cmbBusCount.setSelectedIndex(editTarget.busCount == 2 ? 1 : 0);
        }
        formPanel.add(cmbBusCount, gbc);
        row++;

        // 담당 기사 배정 (1:1 전담 차량 표시)
        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("담당 기사 배정:"), gbc);
        gbc.gridx = 1;
        cmbDriver = new JComboBox<>();
        cmbDriver.addItem("미배정");
        try {
            for (ShuttleDTO.DriverInfo d : adminService.getAllDrivers()) {
                String busTag = (d.assignedPlateNumber != null) ? d.assignedPlateNumber : "차량미연결";
                String itemText = d.driverId + " - " + d.name + " [" + busTag + "]";
                cmbDriver.addItem(itemText);
                if (isEdit && d.driverId.equals(editTarget.primaryDriverId)) {
                    cmbDriver.setSelectedItem(itemText);
                }
            }
        } catch (Exception ignored) {}
        formPanel.add(cmbDriver, gbc);
        row++;

        // 특이사항
        gbc.gridx = 0; gbc.gridy = row;
        formPanel.add(new JLabel("운행 특이사항:"), gbc);
        gbc.gridx = 1;
        txtSpecialNote = new JTextField();
        if (isEdit && editTarget.specialNote != null) {
            txtSpecialNote.setText(editTarget.specialNote);
        }
        formPanel.add(txtSpecialNote, gbc);

        add(new JScrollPane(formPanel), BorderLayout.CENTER);

        // 3. 하단 등록(수정)/취소 버튼
        JPanel bottomPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 10));
        JButton btnConfirm = new JButton(isEdit ? "수정 내용 저장" : "DB에 등록");
        JButton btnCancel = new JButton("취소");

        btnConfirm.setBackground(isEdit ? new Color(52, 152, 219) : new Color(46, 204, 113));
        btnConfirm.setForeground(Color.WHITE);
        btnConfirm.setFont(new Font("맑은 고딕", Font.BOLD, 13));

        btnConfirm.addActionListener(e -> handleSave());
        btnCancel.addActionListener(e -> dispose());

        bottomPanel.add(btnConfirm);
        bottomPanel.add(btnCancel);
        add(bottomPanel, BorderLayout.SOUTH);
    }

    private void handleSave() {
        try {
            int turnNumber = Integer.parseInt(txtTurnNumber.getText().trim());
            String dayRule = (String) cmbDayRule.getSelectedItem();

            Map<String, String> stationInputs = new LinkedHashMap<>();
            for (Map.Entry<String, JTextField> entry : stationFieldMap.entrySet()) {
                String val = entry.getValue().getText().trim();
                if (val.isEmpty()) {
                    JOptionPane.showMessageDialog(this, "[" + entry.getKey() + "] 값을 입력하세요. (미정차는 X 입력)");
                    return;
                }
                stationInputs.put(entry.getKey(), val);
            }

            boolean allowStudentHall = chkStudentHall.isSelected();
            int busCount = cmbBusCount.getSelectedIndex() + 1;
            String note = txtSpecialNote.getText().trim();

            String selectedDriverItem = (String) cmbDriver.getSelectedItem();
            String driverId = (selectedDriverItem != null && selectedDriverItem.contains(" - "))
                    ? selectedDriverItem.split(" - ")[0].trim()
                    : null;

            if (editTarget == null) {
                adminService.addScheduleDispatch(dayType, route, turnNumber, dayRule,
                        stationInputs, allowStudentHall, busCount, note, driverId);
                JOptionPane.showMessageDialog(this, "신규 시간표가 성공적으로 등록되었습니다.");
            } else {
                adminService.updateScheduleDispatch(editTarget.dispatchId, dayType, route, turnNumber, dayRule,
                        stationInputs, allowStudentHall, busCount, note, driverId);
                JOptionPane.showMessageDialog(this, "시간표 수정 내용이 저장되었습니다.");
            }

            if (onSuccessCallback != null) onSuccessCallback.run();
            dispose();
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "운행 순번은 숫자로 입력하세요.");
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "저장 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
        }
    }
}