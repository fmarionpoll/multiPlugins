package plugins.fmp.multiSPOTS.dlg.export;

import java.awt.BorderLayout;
import java.awt.FlowLayout;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JPanel;

import plugins.fmp.multitools.tools.results.ResultsOptions;

/** Export the saved common consumption calculation. */
public class AggregatedSpotsAreasPanel extends JPanel {
	private static final long serialVersionUID = 1L;

	private final JCheckBox fractions = new JCheckBox("fractions", true);
	private final JCheckBox aggregates = new JCheckBox("aggregates", true);
	private final JCheckBox discardNoFlyCage = new JCheckBox("discard cages with no fly", true);

	void init() {
		setLayout(new BorderLayout(8, 0));
		JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT));
		fractions.setToolTipText("Export the saved fraction consumed and its bounds for each included spot.");
		aggregates.setToolTipText("Export the saved consumption sums and bounds by cage, stimulus and concentration.");
		options.add(fractions);
		options.add(aggregates);
		options.add(discardNoFlyCage);
		add(options, BorderLayout.CENTER);

		JButton save = new JButton("save");
		save.setToolTipText("Export the saved calculation at its original sample times.");
		fractions.addItemListener(e -> save.setEnabled(fractions.isSelected() || aggregates.isSelected()));
		aggregates.addItemListener(e -> save.setEnabled(fractions.isSelected() || aggregates.isSelected()));
		save.addActionListener(e -> firePropertyChange("EXPORT_AGGREGATED_SPOTSMEASURES", false, true));
		add(save, BorderLayout.EAST);
	}

	boolean includeFractions() {
		return fractions.isSelected();
	}

	boolean includeAggregates() {
		return aggregates.isSelected();
	}

	void applyTo(ResultsOptions options) {
		options.onlyalive = discardNoFlyCage.isSelected();
	}
}
