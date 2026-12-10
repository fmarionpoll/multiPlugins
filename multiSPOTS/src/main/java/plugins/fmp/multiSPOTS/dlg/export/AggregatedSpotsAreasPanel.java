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
	private final JCheckBox keepFractionGaps = new JCheckBox("keep fraction gaps");
	private final JCheckBox aggregates = new JCheckBox("aggregates", true);
	private final JCheckBox discardNoFlyCage = new JCheckBox("discard cages with no fly", true);

	void init() {
		setLayout(new BorderLayout(8, 0));
		JPanel options = new JPanel(new FlowLayout(FlowLayout.LEFT));
		fractions.setToolTipText("Export the saved fraction consumed for each included spot.");
		keepFractionGaps.setToolTipText("Leave interpolated fraction samples blank in the export.");
		aggregates.setToolTipText("Export the saved consumption sums by cage, stimulus and concentration.");
		options.add(fractions);
		options.add(keepFractionGaps);
		options.add(aggregates);
		options.add(discardNoFlyCage);
		add(options, BorderLayout.CENTER);

		JButton save = new JButton("save");
		save.setToolTipText("Export the saved calculation using the selected format and time range.");
		fractions.addItemListener(e -> {
			keepFractionGaps.setEnabled(fractions.isSelected());
			save.setEnabled(fractions.isSelected() || aggregates.isSelected());
		});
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
		options.keepSpotFractionGaps = fractions.isSelected() && keepFractionGaps.isSelected();
	}
}
