import javax.swing.*;
import java.awt.*;
import java.time.LocalDate;
import java.util.List;

/**
 * 시간표 회차의 기사 배정 다이얼로그.
 *  - 임시 배정: 특정 날짜(기본: 오늘)에만 다른 기사로 바꿈. 그날이 지나면 기본 담당으로 돌아감
 *  - 영구 변경: 기본 담당 기사 자체를 바꿈 (이후 모든 날짜에 적용)
 * 배정하려는 기사가 같은 시간대에 다른 운행을 맡고 있으면 경고 후 확인을 받는다.
 */
public class DriverAssignDialog extends JDialog {

    private final ShuttleAdminService adminService;
    private final int dispatchId;
    private final Runnable onSuccess;

    private JComboBox<String> seqCombo;
    private JRadioButton rbTemporary;
    private JRadioButton rbPermanent;
    private JTextField txtDate;
    private JTextField txtReason;
    private JComboBox<String> driverCombo;
    private JLabel lblCurrent;
    private JButton btnClearTemp;
    private List<ShuttleDTO.DriverBusInfo> drivers;

    public DriverAssignDialog(Frame owner, ShuttleAdminService adminService, int dispatchId, String turnText,
                              int busCount, Runnable onSuccess) {
        super(owner, "기사 배정 - " + turnText + " (ID: " + dispatchId + ")", true);
        this.adminService = adminService;
        this.dispatchId = dispatchId;
        this.onSuccess = onSuccess;
        initUI(turnText, busCount);
        pack();
        setMinimumSize(new Dimension(560, getHeight()));
        setLocationRelativeTo(owner);
    }

    private void initUI(String turnText, int busCount) {
        setLayout(new BorderLayout(10, 10));
        ((JPanel) getContentPane()).setBorder(BorderFactory.createEmptyBorder(15, 18, 15, 18));

        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(6, 6, 6, 6);
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        int row = 0;

        addRow(form, g, row++, "선택 회차:", new JLabel(turnText + " (ID: " + dispatchId + ")"));

        String[] seqItems = new String[busCount];
        for (int i = 0; i < busCount; i++) seqItems[i] = (i + 1) + "호차";
        seqCombo = new JComboBox<>(seqItems);
        // 1대 운행 회차는 고를 것이 없으므로 숨기고 1호차로 처리 (2대 이상일 때만 표시)
        if (busCount > 1) {
            addRow(form, g, row++, "차량 순번:", seqCombo);
        }

        rbTemporary = new JRadioButton("임시 배정 (선택한 날짜만)", true);
        rbPermanent = new JRadioButton("영구 변경 (기본 담당 기사)");
        ButtonGroup bg = new ButtonGroup();
        bg.add(rbTemporary);
        bg.add(rbPermanent);
        JPanel modePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        modePanel.add(rbTemporary);
        modePanel.add(Box.createHorizontalStrut(12));
        modePanel.add(rbPermanent);
        addRow(form, g, row++, "배정 방식:", modePanel);

        txtDate = new JTextField(LocalDate.now().toString(), 10);
        JPanel datePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        JButton btnToday = new JButton("오늘");
        JButton btnTomorrow = new JButton("내일");
        datePanel.add(txtDate);
        datePanel.add(btnToday);
        datePanel.add(btnTomorrow);
        addRow(form, g, row++, "적용 날짜:", datePanel);

        lblCurrent = new JLabel(" ");
        lblCurrent.setFont(new Font("맑은 고딕", Font.PLAIN, 12));
        addRow(form, g, row++, "현재 배정:", lblCurrent);

        driverCombo = new JComboBox<>();
        addRow(form, g, row++, "담당 기사:", driverCombo);

        txtReason = new JTextField();
        txtReason.setToolTipText("예: 김철수 기사 병가, 차량 정비");
        addRow(form, g, row++, "변경 사유:", txtReason);

        JLabel hint = new JLabel("<html><font color='#596579'>※ 임시 배정은 그날만 적용되고, 다음 날부터는 기본 담당 기사로 돌아갑니다.<br>"
                + "※ 같은 시간대에 다른 운행을 맡은 기사를 고르면 저장 전에 경고합니다.</font></html>");
        g.gridx = 0; g.gridy = row; g.gridwidth = 2;
        form.add(hint, g);

        add(form, BorderLayout.CENTER);

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btnClearTemp = new JButton("임시 배정 해제");
        JButton btnSave = new JButton("💾 저장");
        JButton btnCancel = new JButton("취소");
        btnSave.setFont(new Font("맑은 고딕", Font.BOLD, 13));
        btnSave.setBackground(new Color(46, 204, 113));
        btnSave.setForeground(Color.WHITE);
        buttons.add(btnClearTemp);
        buttons.add(btnSave);
        buttons.add(btnCancel);
        add(buttons, BorderLayout.SOUTH);

        try {
            drivers = adminService.getAllDriverBusPairs();
        } catch (Exception ex) {
            drivers = List.of();
            JOptionPane.showMessageDialog(this, "기사 목록을 불러오지 못했습니다: " + ex.getMessage());
        }

        rbTemporary.addActionListener(e -> onModeChanged());
        rbPermanent.addActionListener(e -> onModeChanged());
        seqCombo.addActionListener(e -> refreshCurrent());
        txtDate.addActionListener(e -> refreshCurrent());
        txtDate.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                refreshCurrent();
            }
        });
        btnToday.addActionListener(e -> {
            txtDate.setText(LocalDate.now().toString());
            refreshCurrent();
        });
        btnTomorrow.addActionListener(e -> {
            txtDate.setText(LocalDate.now().plusDays(1).toString());
            refreshCurrent();
        });
        btnSave.addActionListener(e -> save());
        btnClearTemp.addActionListener(e -> clearTemporary());
        btnCancel.addActionListener(e -> dispose());

        onModeChanged();
    }

    private static void addRow(JPanel form, GridBagConstraints g, int row, String label, JComponent field) {
        g.gridwidth = 1;
        g.gridx = 0; g.gridy = row; g.weightx = 0;
        form.add(new JLabel(label), g);
        g.gridx = 1; g.weightx = 1;
        form.add(field, g);
    }

    private boolean isTemporary() {
        return rbTemporary.isSelected();
    }

    private int vehicleSeq() {
        return seqCombo.getSelectedIndex() + 1;
    }

    /** 임시/영구에 따라 날짜·사유 입력과 "기사 없음" 항목 문구를 바꿈 */
    private void onModeChanged() {
        boolean temp = isTemporary();
        txtDate.setEnabled(temp);
        txtReason.setEnabled(temp);

        Object prev = driverCombo.getSelectedItem();
        driverCombo.removeAllItems();
        driverCombo.addItem(temp ? "담당 기사 없음 (그날 이 호차 운행 기사 없음)" : "미배정 (기본 담당 해제)");
        for (ShuttleDTO.DriverBusInfo d : drivers) {
            String plate = d.plateNumber != null ? d.plateNumber : "차량미배정";
            driverCombo.addItem(d.driverId + " - " + d.name + " [" + plate + "]");
        }
        if (prev != null && prev.toString().contains(" - ")) driverCombo.setSelectedItem(prev);
        refreshCurrent();
    }

    /** 고른 호차의 기본 담당과 (임시 모드면) 그 날짜 임시 배정을 표시하고, 콤보 기본값을 맞춤 */
    private void refreshCurrent() {
        try {
            LocalDate date = isTemporary() ? ShuttleAdminService.parseDate(txtDate.getText()) : LocalDate.now();
            ShuttleDTO.SlotAssignment slot = adminService.getSlotAssignment(dispatchId, vehicleSeq(), date);

            String base = slot.baseLabel != null ? slot.baseLabel : "없음";
            StringBuilder sb = new StringBuilder("<html>기본 담당: <b>" + base + "</b>");
            if (isTemporary()) {
                sb.append("<br>").append(date).append(" 임시: ");
                if (!slot.hasOverride) sb.append("없음 (기본 담당이 운행)");
                else sb.append("<b><font color='#C0392B'>")
                        .append(slot.overrideDriverId == null ? "담당 기사 없음" : slot.overrideLabel)
                        .append("</font></b>")
                        .append(slot.overrideReason != null ? " · 사유: " + slot.overrideReason : "");
            }
            lblCurrent.setText(sb.append("</html>").toString());
            btnClearTemp.setEnabled(isTemporary() && slot.hasOverride);

            String selectId = isTemporary() && slot.hasOverride ? slot.overrideDriverId : slot.baseDriverId;
            selectDriver(selectId);
            if (isTemporary() && slot.hasOverride && slot.overrideReason != null) txtReason.setText(slot.overrideReason);
        } catch (IllegalArgumentException ex) {
            lblCurrent.setText("<html><font color='#C0392B'>" + ex.getMessage() + "</font></html>");
            btnClearTemp.setEnabled(false);
        } catch (Exception ex) {
            lblCurrent.setText("조회 실패: " + ex.getMessage());
        }
    }

    private void selectDriver(String driverId) {
        if (driverId == null) {
            driverCombo.setSelectedIndex(0);
            return;
        }
        for (int i = 1; i < driverCombo.getItemCount(); i++) {
            if (driverCombo.getItemAt(i).startsWith(driverId + " - ")) {
                driverCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    private String pickedDriverId() {
        String picked = (String) driverCombo.getSelectedItem();
        return (picked != null && picked.contains(" - ")) ? picked.split(" - ")[0].trim() : null;
    }

    private void save() {
        try {
            String driverId = pickedDriverId();
            LocalDate date = isTemporary() ? ShuttleAdminService.parseDate(txtDate.getText()) : null;

            List<String> conflicts = adminService.findAssignConflicts(driverId, dispatchId, date);
            if (!conflicts.isEmpty()) {
                String msg = "선택한 기사는 " + (date != null ? date + " 에 " : "") + "시간이 겹치는 운행이 있습니다.\n\n"
                        + String.join("\n", conflicts) + "\n\n그래도 배정하시겠습니까?";
                int ok = JOptionPane.showConfirmDialog(this, msg, "배정 시간 겹침", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                if (ok != JOptionPane.YES_OPTION) return;
            }

            if (isTemporary()) {
                adminService.assignTemporary(dispatchId, vehicleSeq(), driverId, date, txtReason.getText());
                JOptionPane.showMessageDialog(this, date + " 임시 배정을 저장했습니다.\n(다른 날짜는 기본 담당 기사가 운행합니다.)");
            } else {
                adminService.assignDriver(dispatchId, driverId, vehicleSeq());
                JOptionPane.showMessageDialog(this, "기본 담당 기사를 변경했습니다. (이후 모든 날짜에 적용)");
            }
            if (onSuccess != null) onSuccess.run();
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "배정 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void clearTemporary() {
        try {
            LocalDate date = ShuttleAdminService.parseDate(txtDate.getText());
            adminService.clearTemporary(dispatchId, vehicleSeq(), date);
            JOptionPane.showMessageDialog(this, date + " 임시 배정을 해제했습니다. 기본 담당 기사가 운행합니다.");
            if (onSuccess != null) onSuccess.run();
            dispose();
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this, "해제 오류: " + ex.getMessage(), "오류", JOptionPane.ERROR_MESSAGE);
        }
    }
}
