package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.table.DefaultTableModel;

import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator.Prepared;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Review;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;

final class SpotReviewWorkloadPreview {
	private final Result baseline;
	private final List<Input> inputs;
	private final JDialog dialog;
	private final JSpinner intact;
	private final JSpinner empty;
	private final JSpinner confirmations;
	private final JLabel summary = new JLabel();
	private final JButton apply = new JButton("Apply preview");
	private final JTable table = new JTable();
	private final JTextArea reasons = new JTextArea(5, 65);
	private final Timer debounce = new Timer(250, e -> calculate());
	private SwingWorker<Comparison, Void> worker;
	private int revision;
	private Comparison comparison;
	private Comparison accepted;

	SpotReviewWorkloadPreview(Component owner, Result baseline, List<Input> inputs) {
		this.baseline = baseline;
		this.inputs = inputs;
		Settings settings = baseline.descriptor.settings;
		intact = new JSpinner(new SpinnerNumberModel(settings.intactRatio * 100, 1.0, 100.0, 1.0));
		empty = new JSpinner(new SpinnerNumberModel(settings.emptyRatio * 100, 0.0, 99.0, 1.0));
		confirmations = new JSpinner(new SpinnerNumberModel(settings.confirmations, 2, 20, 1));
		dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), "Preview review workload",
				java.awt.Dialog.ModalityType.APPLICATION_MODAL);
		dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

		JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEFT));
		controls.add(new JLabel("Intact >= (% reference)"));
		controls.add(intact);
		controls.add(new JLabel("Empty <= (%)"));
		controls.add(empty);
		controls.add(new JLabel("Confirmations"));
		controls.add(confirmations);
		JPanel header = new JPanel(new BorderLayout());
		header.add(controls, BorderLayout.NORTH);
		header.add(summary, BorderLayout.SOUTH);
		dialog.add(header, BorderLayout.NORTH);

		table.setAutoCreateRowSorter(true);
		reasons.setEditable(false);
		reasons.setLineWrap(true);
		reasons.setWrapStyleWord(true);
		table.getSelectionModel().addListSelectionListener(e -> showReasons());
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(table), new JScrollPane(reasons));
		split.setResizeWeight(.75);
		dialog.add(split, BorderLayout.CENTER);

		JButton close = new JButton("Close");
		close.addActionListener(e -> dialog.dispose());
		apply.addActionListener(e -> accept());
		JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT));
		actions.add(new JLabel("Changed thresholds can require revalidating existing decisions."));
		actions.add(apply);
		actions.add(close);
		dialog.add(actions, BorderLayout.SOUTH);
		debounce.setRepeats(false);
		for (JSpinner spinner : Arrays.asList(intact, empty, confirmations)) {
			spinner.addChangeListener(e -> schedule());
		}
		display(new Comparison(baseline, baseline, null));
		apply.setEnabled(false);
		dialog.setSize(900, 520);
		dialog.setLocationRelativeTo(owner);
	}

	Result show() {
		dialog.setVisible(true);
		debounce.stop();
		if (worker != null) {
			worker.cancel(true);
		}
		return accepted == null ? null : accepted.result;
	}

	Prepared acceptedCalculation() {
		return accepted.calculation;
	}

	void copyAppliedThresholds(JSpinner intactPercent, JSpinner emptyPercent, JSpinner confirmationCount) {
		intactPercent.setValue(intact.getValue());
		emptyPercent.setValue(empty.getValue());
		confirmationCount.setValue(confirmations.getValue());
	}

	private void schedule() {
		revision++;
		apply.setEnabled(false);
		summary.setText("Updating preview...");
		debounce.restart();
	}

	private Settings settings() {
		return new Settings(((Number) intact.getValue()).doubleValue() / 100,
				((Number) empty.getValue()).doubleValue() / 100, ((Number) confirmations.getValue()).intValue());
	}

	private void calculate() {
		if (worker != null) {
			return;
		}
		final Settings candidate;
		try {
			candidate = settings();
		} catch (IllegalArgumentException e) {
			summary.setText(e.getMessage());
			return;
		}
		int requested = revision;
		worker = new SwingWorker<Comparison, Void>() {
			@Override
			protected Comparison doInBackground() {
				Prepared calculation = SpotSecondaryCalculator.prepare(inputs, baseline.descriptor.sources, candidate);
				Result next = calculation.result(baseline.decisions, baseline.decisionHistory);
				return new Comparison(baseline, next, calculation);
			}

			@Override
			protected void done() {
				worker = null;
				if (!dialog.isDisplayable()) {
					return;
				}
				if (requested != revision) {
					if (!debounce.isRunning()) {
						calculate();
					}
					return;
				}
				try {
					display(get());
					apply.setEnabled(!baseline.descriptor.inputFingerprint.equals(
							comparison.result.descriptor.inputFingerprint));
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					summary.setText("Preview interrupted.");
				} catch (ExecutionException e) {
					summary.setText("Preview failed: " + e.getCause().getMessage());
				}
			}
		};
		worker.execute();
	}

	private void accept() {
		try {
			intact.commitEdit();
			empty.commitEdit();
			confirmations.commitEdit();
			if (apply.isEnabled()) {
				accepted = comparison;
				dialog.dispose();
			}
		} catch (ParseException e) {
			summary.setText("Enter valid threshold and confirmation values.");
		}
	}

	private void display(Comparison next) {
		table.clearSelection();
		comparison = next;
		table.setModel(new DefaultTableModel(next.rows.toArray(new Object[0][]),
				new String[] { "Spot", "Review before", "Review after", "Final quantity before",
						"Final quantity after", "Earlier fraction or bounds" }) {
			private static final long serialVersionUID = 1L;

			@Override
			public boolean isCellEditable(int row, int column) {
				return false;
			}
		});
		summary.setText(next.summary);
		if (table.getRowCount() > 0) {
			table.setRowSelectionInterval(0, 0);
		} else {
			reasons.setText("No spot outcomes changed.");
		}
	}

	private void showReasons() {
		int row = table.getSelectedRow();
		if (row < 0) {
			reasons.setText("");
			return;
		}
		reasons.setText(comparison.reasons.get(table.convertRowIndexToModel(row)));
		reasons.setCaretPosition(0);
	}

	private static final class Comparison {
		final Result result;
		final Prepared calculation;
		final String summary;
		final List<Object[]> rows = new ArrayList<>();
		final List<String> reasons = new ArrayList<>();

		Comparison(Result baseline, Result result, Prepared calculation) {
			this.result = result;
			this.calculation = calculation;
			Map<String, Fraction> previous = new LinkedHashMap<>();
			for (Fraction fraction : baseline.fractions) {
				previous.put(fraction.spot, fraction);
			}
			int entered = 0;
			int left = 0;
			for (Fraction after : result.fractions) {
				Fraction before = previous.get(after.spot);
				if (before.review != Review.REQUIRED && after.review == Review.REQUIRED) {
					entered++;
				}
				if (before.review == Review.REQUIRED && after.review != Review.REQUIRED) {
					left++;
				}
				String beforeFinal = finalQuantity(before);
				String afterFinal = finalQuantity(after);
				boolean earlierChanged = before != after && earlierChanged(before, after);
				if (before.review != after.review || !beforeFinal.equals(afterFinal) || earlierChanged
						|| !before.explanation.equals(after.explanation)) {
					rows.add(new Object[] { after.spot, before.review, after.review, beforeFinal, afterFinal,
							earlierChanged ? "Changed" : "" });
					reasons.add("Before\n" + before.explanation + "\n\nAfter\n" + after.explanation);
				}
			}
			summary = "Required " + count(baseline, Review.REQUIRED) + " to " + count(result, Review.REQUIRED)
					+ " (" + entered + " entering, " + left + " leaving)  |  Optional "
					+ count(baseline, Review.OPTIONAL) + " to " + count(result, Review.OPTIONAL)
					+ "  |  " + rows.size() + " changed spots";
		}

		private static long count(Result result, Review review) {
			return result.fractions.stream().filter(fraction -> fraction.review == review).count();
		}

		private static String finalQuantity(Fraction fraction) {
			if (fraction.excluded) {
				return "Excluded";
			}
			int last = fraction.consumed.length - 1;
			if (last < 0) {
				return "Unknown";
			}
			double value = fraction.consumed[last];
			return Double.isFinite(value) ? Double.toString(value)
					: "Unknown [" + fraction.lower[last] + ", " + fraction.upper[last] + "]";
		}

		private static boolean earlierChanged(Fraction before, Fraction after) {
			for (int i = 0; i < before.times.length - 1; i++) {
				if (Double.compare(before.consumed[i], after.consumed[i]) != 0
						|| before.lower[i] != after.lower[i] || before.upper[i] != after.upper[i]) {
					return true;
				}
			}
			return false;
		}
	}
}
