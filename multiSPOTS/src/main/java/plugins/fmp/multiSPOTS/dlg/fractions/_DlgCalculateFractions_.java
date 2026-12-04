package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;

import javax.swing.JButton;
import javax.swing.JPanel;

import icy.gui.component.PopupPanel;
import plugins.fmp.multiSPOTS.MultiSPOTS;

public final class _DlgCalculateFractions_ extends JPanel {
	private static final long serialVersionUID = 1L;
	private final CalculateSpotConsumptionPanel workspace = new CalculateSpotConsumptionPanel();

	public void init(JPanel mainPanel, String title, MultiSPOTS parent) {
		workspace.bind(parent);
		PopupPanel section = new PopupPanel(title);
		section.getMainPanel().setLayout(new BorderLayout());
		JButton open = new JButton("Calculate / review spot consumption");
		JButton manualEdit = new JButton("Manual edit");
		manualEdit.setToolTipText("Edit individual spot fractions; use Save in the calculation window to save changes");
		open.addActionListener(e -> workspace.open());
		manualEdit.addActionListener(e -> workspace.openManualEdit());
		JPanel actions = new JPanel(new BorderLayout(5, 0));
		actions.add(open, BorderLayout.CENTER);
		actions.add(manualEdit, BorderLayout.EAST);
		section.getMainPanel().add(actions);
		section.collapse();
		mainPanel.add(section);
	}
}
