package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.event.ItemEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;
import javax.swing.table.DefaultTableModel;

import org.jfree.chart.ChartPanel;
import org.jfree.chart.plot.PlotRenderingInfo;
import org.jfree.chart.plot.XYPlot;
import org.jfree.data.Range;

import icy.gui.frame.IcyFrame;
import icy.gui.frame.IcyFrameAdapter;
import icy.gui.frame.IcyFrameEvent;
import icy.gui.viewer.Viewer;
import icy.gui.viewer.ViewerEvent;
import icy.gui.viewer.ViewerEvent.ViewerEventType;
import icy.gui.viewer.ViewerListener;
import icy.sequence.DimensionId;
import icy.sequence.Sequence;
import icy.sequence.SequenceEvent;
import icy.sequence.SequenceListener;
import plugins.fmp.multiSPOTS.MultiSPOTS;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryCalculator.Prepared;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryInputLoader.Strip;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Decision;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Calibration;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.ArchivedDecision;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.DecisionKind;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Fraction;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Input;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.ManualInterval;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Result;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Review;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Settings;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.Source;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryPolicy;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryStore.PrimaryEvidenceChangedException;
import plugins.fmp.multitools.tools.chart.interaction.SpotChartRoiFocus;

/** Calculate, review with external zoomable evidence, then save one secondary snapshot. */
public final class CalculateSpotConsumptionPanel extends JPanel implements SequenceListener, ViewerListener {
	private static final long serialVersionUID = 1L;
	private static final int REQUIRED_FILTER = 0;
	private static final int OPTIONAL_FILTER = 1;
	private static final int ALL_SPOTS_FILTER = 2;
	private static final int MANUAL_PLATEAUS_FILTER = 3;
	private static final int REVIEWED_SPOTS_FILTER = 4;
	private static final int PARTIAL_PROPOSALS_FILTER = 5;
	private static final int CONTROL_ANOMALIES_FILTER = 6;

	private static final String TIP_REASON = "Optional: add the basis for your review decision.";

	final JList<Source> calculationInputs = new JList<>(catalog());
	final JList<Source> evidenceInputs = new JList<>(catalog());
	final JComboBox<String> reviewFilter = new JComboBox<>(
			new String[] { "Required", "Optional", "All spots", "Manual plateaus", "Reviewed spots", "Partial proposals", "Control anomalies" });
	final JButton calculate = new JButton("1. Calculate");
	private final JButton batch = new JButton("Calculate and save ALL series (current to last)");
	private final JButton stopBatch = new JButton("Stop after current experiment");
	private volatile boolean stopRequested;
	final JButton inspect = new JButton("2. Review selected");
	final JButton save = new JButton("3. Save");

	private final DefaultTableModel tableModel = new DefaultTableModel(
			new String[] { "Spot", "Cage", "Review", "Final consumed", "Reason / provenance" }, 0) {
		private static final long serialVersionUID = 1L;

		@Override
		public boolean isCellEditable(int row, int column) {
			return false;
		}
	};
	private NoFlyControls controls = NoFlyControls.NONE;
	private final JTable reviewTable = new JTable(tableModel) {
		private static final long serialVersionUID = 1L;
		@Override public Component prepareRenderer(javax.swing.table.TableCellRenderer renderer, int row, int column) {
			Component cell = super.prepareRenderer(renderer, row, column);
			if (!isRowSelected(row)) {
				int id = (Integer) getModel().getValueAt(convertRowIndexToModel(row), 1);
				cell.setBackground(controls.flyCount(id) == 0 ? Color.LIGHT_GRAY : getBackground());
			}
			return cell;
		}
	};
	private final JComboBox<DecisionKind> decisionKind = new JComboBox<>(DecisionKind.values());
	private final JSpinner frame = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
	private final JLabel frameLabel = new JLabel("First consumed camera frame (T starts at 0)");
	private final JPanel plateauFields = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 3));
	private final JLabel plateauEndLabel = new JLabel("Last plateau camera frame (inclusive)");
	private final JSpinner plateauEnd = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
	private final JSpinner consumed = new JSpinner(new SpinnerNumberModel(0.90, 0.0, 1.0, 0.01));
	private final JTextField reason = new JTextField(32);
	private final JSpinner intactPercent = new JSpinner(new SpinnerNumberModel(80.0, 1.0, 100.0, 1.0));
	private final JSpinner emptyPercent = new JSpinner(new SpinnerNumberModel(12.0, 0.0, 99.0, 1.0));
	private final JSpinner confirmations = new JSpinner(new SpinnerNumberModel(3, 2, 20, 1));
	private final JLabel summary = new JLabel("Calculate from primary measurements. Nothing is saved until Save.");
	private final JLabel savedReviewStatus = new JLabel();
	private final JLabel lastAppliedReview = new JLabel();
	private final JTextArea explanation = new JTextArea(4, 70);
	private final JButton rulesButton = new JButton("How fractions are determined");
	private final JButton preview = new JButton("Preview review workload");
	private final JButton proposePartial = new JButton("Preview partial proposals");
	private final JButton decisionHistory = new JButton("Decision history");
	private final JButton apply = new JButton("Apply review decision");
	private final JButton confirmRetainedDecision = new JButton("Confirm prior decision");
	private final JButton clearDecision = new JButton("Remove decision");
	private final JButton evidence = new JButton("Show evidence");
	private final JButton aggregates = new JButton("Show aggregate");
	private final JButton goToFrameButton = new JButton("Go to frame");

	private MultiSPOTS parent;
	private Experiment experiment;
	private Path resultsDirectory;
	private Path binDirectory;
	private SpotSecondaryInputLoader.Loaded loaded;
	private double[] recordedCameraClock = new double[0];
	private List<Input> calculationData;
	private Prepared prepared;
	private boolean reviewInputsCurrent;
	private Result result;
	private final Map<String, Decision> decisions = new LinkedHashMap<>();
	private final Map<String, PartialConsumptionProposal> partialProposals = new LinkedHashMap<>();
	private final Map<String, Map<Source, Calibration>> calibrations = new LinkedHashMap<>();
	private boolean displayingDecision;
	private boolean busy;
	private boolean refreshingRows;
	private boolean dirty;
	private String savedInputFingerprint;
	private boolean selectingExperiment;
	private boolean closing;
	// Calculated results can be saved without treating calculation alone as a user edit.
	private boolean reviewDirty;
	private PrimaryEvidenceChangedException changedEvidence;
	private SwingWorker<Runnable, Void> savedAnalysisLookup;
	private boolean manualEditAfterLoad;
	private Experiment acceptedExperiment;
	private IcyFrame workspace;
	private IcyFrame evidenceFrame;
	private String reviewedSpot;
	private Strip requestedStrip;
	private SwingWorker<BufferedImage, Void> stripLoader;
	private Sequence cursorSequence;
	private Viewer cursorViewer;
	private IcyFrame aggregateFrame;
	private final ManualFractionPanel manualFraction = new ManualFractionPanel(
			() -> editManualIntervals(false), () -> editManualIntervals(true));
	private final ChartPanel aggregateChart = new ChartPanel(null);
	private List<Source> usedSources = new ArrayList<>();
	private Settings usedSettings = Settings.defaults();

	public CalculateSpotConsumptionPanel() {
		init();
	}

	private void init() {
		manualFraction.bindFrameNavigation(this::seekCameraMinutes);
		manualFraction.bindCalibrations(calibrations, this::calibrationChanged);
		manualFraction.bindSpotSelection(this::selectManualSpot);
		manualFraction.bindIntervalEditsChanged(this::refreshActions);
		setLayout(new BorderLayout(6, 6));
		FlowLayout flowLayout = new FlowLayout(FlowLayout.LEFT, 5, 3);

		calculationInputs.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		calculationInputs.setVisibleRowCount(4);
		calculationInputs.setSelectedIndices(new int[] { 0, 1 });
		evidenceInputs.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		evidenceInputs.setVisibleRowCount(4);
		evidenceInputs.setSelectedIndices(new int[] { 0, 1 });

		JPanel calculationSourcePanel = new JPanel(new BorderLayout());
		calculationSourcePanel.setBorder(BorderFactory.createTitledBorder("Use for calculation (Ctrl-click for multiple)"));
		calculationSourcePanel.add(new JScrollPane(calculationInputs));

		JPanel evidenceSourcePanel = new JPanel(new BorderLayout());
		evidenceSourcePanel.setBorder(BorderFactory.createTitledBorder("Show in manual fraction (does not change calculation)"));
		evidenceSourcePanel.add(new JScrollPane(evidenceInputs));

		JPanel sourceListsPanel = new JPanel(new GridLayout(1, 2, 8, 0));
		sourceListsPanel.add(calculationSourcePanel);
		sourceListsPanel.add(evidenceSourcePanel);

		JPanel thresholdPanel = new JPanel(flowLayout);
		thresholdPanel.add(new JLabel("Intact >= (% reference)"));
		thresholdPanel.add(intactPercent);
		thresholdPanel.add(new JLabel("Empty <= (%)"));
		thresholdPanel.add(emptyPercent);
		thresholdPanel.add(new JLabel("Confirmations"));
		thresholdPanel.add(confirmations);
		thresholdPanel.add(rulesButton);
		thresholdPanel.add(preview);
		thresholdPanel.add(proposePartial);

		JPanel workflowPanel = new JPanel(flowLayout);
		workflowPanel.add(calculate);
		workflowPanel.add(inspect);
		workflowPanel.add(save);
		workflowPanel.add(new JLabel("Review"));
		workflowPanel.add(reviewFilter);
		workflowPanel.add(decisionHistory);
		workflowPanel.add(aggregates);

		JPanel statusPanel = new JPanel(new BorderLayout(12, 0));
		statusPanel.setBorder(BorderFactory.createEmptyBorder(0, 5, 0, 5));
		statusPanel.add(savedReviewStatus, BorderLayout.WEST);
		statusPanel.add(summary, BorderLayout.CENTER);

		JPanel topPanel = new JPanel();
		topPanel.setLayout(new BoxLayout(topPanel, BoxLayout.Y_AXIS));
		topPanel.add(sourceListsPanel);
		topPanel.add(thresholdPanel);
		topPanel.add(workflowPanel);
		JPanel batchPanel = new JPanel(flowLayout);
		batchPanel.add(batch);
		batchPanel.add(stopBatch);
		stopBatch.setVisible(false);
		topPanel.add(batchPanel);
		topPanel.add(statusPanel);
		add(topPanel, BorderLayout.NORTH);

		reviewTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
		reviewTable.setAutoCreateRowSorter(true);
		reviewTable.setToolTipText("Grey rows indicate cages recorded with zero flies.");
		reviewTable.getRowSorter().addRowSorterListener(e -> {
			if (!refreshingRows) publishBrowsableSpots();
		});
		explanation.setEditable(false);
		explanation.setLineWrap(true);
		explanation.setWrapStyleWord(true);
		decisionKind.setRenderer(new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;

			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
					boolean focus) {
				Component component = super.getListCellRendererComponent(list, value, index, selected, focus);
				if (value instanceof DecisionKind) {
					setText(value == DecisionKind.MANUAL_INTERVALS ? "Zero before this frame, then plateau"
							: decisionLabel((DecisionKind) value));
				}
				return component;
			}
		});
		consumed.setEditor(new JSpinner.NumberEditor(consumed, "0.00##"));
		consumed.setToolTipText("Cumulative fraction consumed: 0 = intact, 1 = fully consumed.");

		JPanel decisionPanel = new JPanel(flowLayout);
		decisionPanel.add(decisionKind);
		decisionPanel.add(frameLabel);
		decisionPanel.add(frame);
		decisionPanel.add(goToFrameButton);
		plateauFields.add(plateauEndLabel);
		plateauFields.add(plateauEnd);
		plateauFields.add(new JLabel("Fraction consumed"));
		plateauFields.add(consumed);
		refreshDecisionFields();

		JPanel reasonPanel = new JPanel(flowLayout);
		reasonPanel.add(new JLabel("Reason (optional)"));
		reasonPanel.add(reason);
		reasonPanel.add(apply);
		reasonPanel.add(confirmRetainedDecision);
		reasonPanel.add(clearDecision);
		reasonPanel.add(evidence);

		JPanel reviewControlsPanel = new JPanel();
		reviewControlsPanel.setLayout(new BoxLayout(reviewControlsPanel, BoxLayout.Y_AXIS));
		reviewControlsPanel.add(new JScrollPane(explanation));
		reviewControlsPanel.add(decisionPanel);
		reviewControlsPanel.add(plateauFields);
		reviewControlsPanel.add(reasonPanel);
		lastAppliedReview.setVisible(false);
		reviewControlsPanel.add(lastAppliedReview);

		JSplitPane splitPane = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(reviewTable), reviewControlsPanel);
		splitPane.setResizeWeight(.65);
		add(splitPane, BorderLayout.CENTER);

		defineToolTips();
		defineActionListeners();
		refreshActions();
	}

	private void defineToolTips() {
		reason.setToolTipText(TIP_REASON);
		preview.setToolTipText("Calculate first, then compare threshold changes against the displayed result");
		confirmRetainedDecision.setToolTipText("Keep the prior decision exactly as recorded after checking the current evidence");
	}

	private void defineActionListeners() {
		rulesButton.addActionListener(e -> showPolicy());
		preview.addActionListener(e -> previewWorkload());
		proposePartial.addActionListener(e -> previewPartialProposals());
		calculate.addActionListener(e -> calculateNow());
		batch.addActionListener(e -> calculateSeries());
		stopBatch.addActionListener(e -> {
			stopRequested = true;
			stopBatch.setEnabled(false);
		});
		inspect.addActionListener(e -> showEvidence());
		save.addActionListener(e -> saveNow(null));
		aggregates.addActionListener(e -> showAggregates());
		reviewFilter.addActionListener(e -> refreshRows());
		decisionHistory.addActionListener(e -> showDecisionHistory());

		apply.addActionListener(e -> applyDecision());
		confirmRetainedDecision.addActionListener(e -> confirmSelectedDecision());
		clearDecision.addActionListener(e -> removeDecision());
		evidence.addActionListener(e -> showEvidence());
		goToFrameButton.addActionListener(e -> goToFrame());
		decisionKind.addActionListener(e -> {
			refreshDecisionFields();
			refreshActions();
		});

		calculationInputs.addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				recipeChanged();
			}
		});
		intactPercent.addChangeListener(e -> recipeChanged());
		emptyPercent.addChangeListener(e -> recipeChanged());
		confirmations.addChangeListener(e -> recipeChanged());

		reviewTable.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting()) {
				selectRow();
			}
		});
		reviewTable.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent e) {
				if (e.getClickCount() == 2) {
					showEvidence();
				}
			}
		});
	}

	private void refreshDecisionFields() {
		boolean plateau = isPlateauDecision(decisionKind.getSelectedItem());
		boolean bounded = decisionKind.getSelectedItem() == DecisionKind.MANUAL_PLATEAU;
		frame.setEnabled(plateau || decisionKind.getSelectedItem() == DecisionKind.CONSUMED_FROM);
		frameLabel.setText(plateau ? "First plateau camera frame (T starts at 0)"
				: "First consumed camera frame (T starts at 0)");
		if (bounded && (!plateauFields.isVisible() || !plateauEnd.isVisible())) {
			plateauEnd.setValue(Math.max(0, cameraClock().length - 1));
		}
		plateauEndLabel.setVisible(bounded);
		plateauEnd.setVisible(bounded);
		plateauFields.setVisible(plateau);
	}

	private static boolean isPlateauDecision(Object kind) {
		return kind == DecisionKind.MANUAL_PLATEAU || kind == DecisionKind.MANUAL_INTERVALS;
	}

	private void showPolicy() {
		JTextArea text = new JTextArea(SpotSecondaryPolicy.description(), 24, 85);
		text.setEditable(false);
		text.setLineWrap(true);
		text.setWrapStyleWord(true);
		JOptionPane.showMessageDialog(this, new JScrollPane(text), "Calculation policy", JOptionPane.INFORMATION_MESSAGE);
	}

	void bind(MultiSPOTS parent) {
		this.parent = parent;
		acceptedExperiment = selectedExperiment();
		parent.expListComboLazy.addItemListener(e -> {
			if (selectingExperiment) {
				return;
			}
			if (e.getStateChange() == ItemEvent.SELECTED) {
				changeExperiment(selectedExperiment());
			} else if (selectedExperiment() == null) {
				SwingUtilities.invokeLater(() -> {
					if (selectedExperiment() == null) changeExperiment(null);
				});
			}
		});
	}

	private Experiment selectedExperiment() {
		int index = parent == null ? -1 : parent.expListComboLazy.getSelectedIndex();
		return index < 0 ? null : parent.expListComboLazy.getItemAtNoLoad(index);
	}

	private void changeExperiment(Experiment selected) {
		if (selected == acceptedExperiment) {
			return;
		}
		if (busy || (reviewDirty && JOptionPane.showConfirmDialog(this,
				"Discard unsaved review decisions before changing experiment?", "Unsaved review decisions",
				JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)) {
			selectingExperiment = true;
			try {
				parent.expListComboLazy.setSelectedItem(acceptedExperiment);
			} finally {
				selectingExperiment = false;
			}
			return;
		}
		acceptedExperiment = selected;
		cancelSavedAnalysisLookup();
		clearState("Experiment changed. Calculate from primary measurements.");
		if (workspace != null && workspace.isVisible()) loadSavedAnalysis(selected);
	}

	void open() {
		if (workspace == null || !workspace.isVisible()) {
			workspace = new IcyFrame("Calculate spot consumption - Calculate / Review / Save", true, true, true, true);
			workspace.setLayout(new BorderLayout());
			workspace.add(this);
			workspace.setSize(1150, 700);
			workspace.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
			workspace.addFrameListener(new IcyFrameAdapter() {
				@Override
				public void icyFrameClosing(IcyFrameEvent e) {
					if (closing || busy) {
						return;
					}
					if (reviewDirty) {
						String blocked = saveRecalculationReason();
						String saveOption = blocked == null ? "Save" : "Recalculate and save";
						String message = "Review decisions have not been saved.";
						if (blocked != null) message += "\n" + blocked;
						int choice = JOptionPane.showOptionDialog(CalculateSpotConsumptionPanel.this,
								message, "Close calculation", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
								null, new String[] { saveOption, "Discard", "Cancel" }, "Cancel");
						if (choice == 0) {
							if (blocked == null) saveNow(CalculateSpotConsumptionPanel.this::closeWorkspace);
							else recalculateAndSave(CalculateSpotConsumptionPanel.this::closeWorkspace);
							return;
						}
						if (choice != 1) {
							return;
						}
					}
					closeWorkspace();
				}
			});
			workspace.addToDesktopPane();
			workspace.center();
			workspace.setVisible(true);
			loadSavedAnalysis(selectedExperiment());
		}
		workspace.requestFocus();
	}

	private void loadSavedAnalysis(Experiment selected) {
		cancelSavedAnalysisLookup();
		String directory = selected == null ? null : selected.getResultsDirectory();
		savedReviewStatus.setToolTipText(null);
		if (directory == null || directory.trim().isEmpty()) {
			savedReviewStatus.setText("No experiment results selected");
			return;
		}
		Path results = Paths.get(directory);
		List<Source> displayed = evidenceInputs.getSelectedValuesList();
		savedReviewStatus.setText("Loading saved consumption...");
		savedAnalysisLookup = new SwingWorker<Runnable, Void>() {
			@Override protected Runnable doInBackground() throws Exception {
				Result saved = SpotSecondaryStore.read(results);
				if (saved == null) {
					return () -> {
						savedReviewStatus.setText("No saved consumption calculation");
						summary.setText("Calculate from primary measurements. Nothing is saved until Save.");
					};
				}
				Set<Source> requested = new LinkedHashSet<>(saved.descriptor.sources);
				requested.addAll(displayed);
				SpotSecondaryInputLoader.Loaded input;
				Path bin;
				String warning;
				try {
					bin = calculationBin(results, saved.descriptor.sources, requested);
					input = SpotSecondaryInputLoader.load(selected, results, bin, new ArrayList<>(requested));
					SpotSecondaryInputLoader.verifySampling(results, saved.descriptor.sources, input);
					String fingerprint = SpotSecondaryCalculator.fingerprint(input.inputs, saved.descriptor.sources,
							saved.descriptor.settings);
					warning = saved.descriptor.inputFingerprint.equals(fingerprint) ? null
							: "Primary inputs or calculation rules changed. Click 1. Calculate before editing.";
				} catch (Exception failure) {
					return () -> installSavedAnalysis(selected, results, null, saved, null,
							"Could not load primary evidence. " + failure.getMessage());
				}
				return () -> installSavedAnalysis(selected, results, bin, saved, input, warning);
			}

			@Override protected void done() {
				if (savedAnalysisLookup != this) return;
				savedAnalysisLookup = null;
				boolean openManual = manualEditAfterLoad;
				manualEditAfterLoad = false;
				try {
					get().run();
					if (openManual) openManualForCurrentExperiment();
				} catch (Exception failure) {
					Throwable cause = failure.getCause() == null ? failure : failure.getCause();
					savedReviewStatus.setText("Could not read saved consumption calculation");
					savedReviewStatus.setToolTipText(cause.getMessage());
				}
				refreshActions();
			}
		};
		refreshActions();
		savedAnalysisLookup.execute();
	}

	private void cancelSavedAnalysisLookup() {
		SwingWorker<Runnable, Void> pending = savedAnalysisLookup;
		savedAnalysisLookup = null;
		manualEditAfterLoad = false;
		if (pending != null) pending.cancel(true);
	}

	void installSavedAnalysis(Experiment selected, Path results, Path bin, Result saved,
			SpotSecondaryInputLoader.Loaded input, String warning) {
		experiment = selected;
		resultsDirectory = results;
		binDirectory = bin;
		usedSources = saved.descriptor.sources;
		usedSettings = saved.descriptor.settings;
		Set<Source> choices = new LinkedHashSet<>(Arrays.asList(catalog()));
		choices.addAll(usedSources);
		List<Source> selectedInCatalogOrder = new ArrayList<>(choices);
		selectedInCatalogOrder.retainAll(usedSources);
		if (!selectedInCatalogOrder.equals(usedSources)) {
			choices = new LinkedHashSet<>(usedSources);
			choices.addAll(Arrays.asList(catalog()));
		}
		List<Source> sources = new ArrayList<>(choices);
		calculationInputs.setListData(sources.toArray(new Source[0]));
		calculationInputs.setSelectedIndices(usedSources.stream().mapToInt(sources::indexOf).toArray());
		intactPercent.setValue(usedSettings.intactRatio * 100);
		emptyPercent.setValue(usedSettings.emptyRatio * 100);
		confirmations.setValue(usedSettings.confirmations);
		setLoadedInputs(input);
		calculationData = input == null ? null : input.inputs;
		prepared = null;
		changedEvidence = null;
		reviewInputsCurrent = input != null && warning == null;
		calibrations.clear();
		saved.calibrations.forEach((spot, levels) -> calibrations.put(spot, new LinkedHashMap<>(levels)));
		decisions.clear();
		decisions.putAll(saved.decisions);
		dirty = false;
		reviewDirty = false;
		savedInputFingerprint = saved.descriptor.inputFingerprint;
		result = saved;
		lastAppliedReview.setVisible(false);
		partialProposals.clear();
		showSavedReview(saved.decisions.size(), saved.decisionHistory.size());
		if (warning != null) {
			savedReviewStatus.setToolTipText(warning);
		}
		if (reviewFilter.getSelectedIndex() != ALL_SPOTS_FILTER) reviewFilter.setSelectedIndex(ALL_SPOTS_FILTER);
		else refreshRows();
		if (aggregateFrame != null && aggregateFrame.isVisible()) updateAggregateChart();
	}

	private void showSavedReview(int decisions, int archived) {
		String text = decisions == 0 ? "Saved calculation, no active review decisions"
				: decisions == 1 ? "1 saved review decision" : decisions + " saved review decisions";
		if (archived > 0) text += archived == 1 ? " | 1 archived decision" : " | " + archived + " archived decisions";
		savedReviewStatus.setText(text);
		savedReviewStatus.setToolTipText(null);
	}

	void openManualEdit() {
		open();
		if (savedAnalysisLookup != null) {
			manualEditAfterLoad = true;
			return;
		}
		openManualForCurrentExperiment();
	}

	private void openManualForCurrentExperiment() {
		if (busy) {
			return;
		}
		// Manual editing must include spots outside the default required-review filter.
		reviewFilter.setSelectedIndex(ALL_SPOTS_FILTER);
		if (result == null) {
			calculateNow(this::showEvidence);
		} else if (selectedInput() == null) {
			summary.setText("Saved fractions are displayed. Primary evidence for the selected spot is unavailable.");
		} else {
			showEvidence();
		}
	}

	private void closeWorkspace() {
		closing = true;
		cancelSavedAnalysisLookup();
		workspace.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
		workspace.close();
		workspace = null;
		clearState("Calculate from primary measurements. Nothing is saved until Save.");
		closing = false;
	}

	private void clearState(String message) {
		lastAppliedReview.setVisible(false);
		listenForCameraFrames(null);
		reviewedSpot = null;
		requestKymograph(null);
		calibrations.clear();
		manualFraction.clear();
		controls = NoFlyControls.NONE;
		manualFraction.setControls(controls);
		aggregateChart.setChart(null);
		aggregateChart.getChartRenderingInfo().clear();
		result = null;
		loaded = null;
		recordedCameraClock = new double[0];
		calculationData = null;
		prepared = null;
		reviewInputsCurrent = false;
		experiment = null;
		resultsDirectory = null;
		binDirectory = null;
		decisions.clear();
		partialProposals.clear();
		dirty = false;
		reviewDirty = false;
		savedInputFingerprint = null;
		changedEvidence = null;
		tableModel.setRowCount(0);
		explanation.setText("");
		summary.setText(message);
		if (evidenceFrame != null) {
			evidenceFrame.close();
			evidenceFrame = null;
		}
		if (aggregateFrame != null) {
			aggregateFrame.close();
			aggregateFrame = null;
		}
		refreshActions();
	}

	private Settings currentSettings() throws java.text.ParseException {
		intactPercent.commitEdit();
		emptyPercent.commitEdit();
		confirmations.commitEdit();
		return new Settings(((Number) intactPercent.getValue()).doubleValue() / 100,
				((Number) emptyPercent.getValue()).doubleValue() / 100,
				((Number) confirmations.getValue()).intValue());
	}

	private void calculateSeries() {
		if (busy || savedAnalysisLookup != null || parent == null) return;
		if (reviewDirty || hasPendingManualIntervals()) {
			JOptionPane.showMessageDialog(this, "Save your review edits before starting the batch.");
			return;
		}
		try {
			Settings settings = currentSettings();
			List<Source> sources = new ArrayList<>(calculationInputs.getSelectedValuesList());
			if (sources.isEmpty()) throw new IllegalArgumentException("Select at least one calculation input");
			int first = parent.expListComboLazy.getSelectedIndex();
			if (first < 0) throw new IllegalArgumentException("Open an experiment first");
			List<Path> directories = new ArrayList<>();
			for (int i = first; i < parent.expListComboLazy.getItemCount(); i++) {
				Experiment exp = parent.expListComboLazy.getItemAtNoLoad(i);
				String directory = exp == null ? null : exp.getResultsDirectory();
				directories.add(directory == null || directory.trim().isEmpty() ? null : Paths.get(directory));
			}
			Path current = directories.get(0);
			if (current == null) throw new IllegalArgumentException("No results directory for the selected experiment");
			JCheckBox replace = new JCheckBox("Recalculate and replace existing results, retaining saved reviews and calibrations");
			String message = "Calculate and save " + directories.size() + " experiments starting at #" + (first + 1)
					+ "?\nInputs: " + sources + "\nIntact " + intactPercent.getValue() + "%, empty "
					+ emptyPercent.getValue() + "%, confirmations " + settings.confirmations
					+ (sources.stream().anyMatch(s -> s.method.isKymographDerived())
							? "\nOnly bins matching every camera timestamp will be used. Experiments without a match will be skipped." : "")
					+ "\nSpots requiring review will be saved and flagged. Changed evidence may require reconfirmation."
					+ "\nExisting results will be skipped unless you choose to replace them.";
			Object[] options = { message, replace };
			if (JOptionPane.showConfirmDialog(this, options, "Calculate and save series",
					JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
			boolean overwrite = replace.isSelected();
			stopRequested = false;
			stopBatch.setVisible(true);
			stopBatch.setEnabled(true);
			task("Starting batch...", () -> {
				SpotConsumptionBatch.Report report = SpotConsumptionBatch.run(directories, sources, settings,
						overwrite, () -> stopRequested, progress -> SwingUtilities.invokeLater(() -> summary.setText(progress)));
				return () -> {
					stopBatch.setVisible(false);
					Experiment selected = selectedExperiment();
					if (report.firstSaved && selected != null && selected.getResultsDirectory() != null
							&& current.equals(Paths.get(selected.getResultsDirectory()))
							&& !reviewDirty && !hasPendingManualIntervals()) {
						clearState("Loading batch results...");
						loadSavedAnalysis(selected);
					} else summary.setText(report.summary());
					JTextArea details = new JTextArea(report.details.toString(), 16, 76);
					details.setEditable(false);
					details.setLineWrap(true);
					details.setWrapStyleWord(true);
					details.setCaretPosition(0);
					JOptionPane.showMessageDialog(this, new Object[] { report.summary(), new JScrollPane(details) },
							"Spot consumption batch", report.failed == 0 ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
				};
			}, failure -> {
				stopBatch.setVisible(false);
				showCalculationFailure(failure);
			});
		} catch (Exception failure) {
			showCalculationFailure(failure);
		}
	}

	private void calculateNow() {
		calculateNow(null);
	}

	private void calculateNow(Runnable after) {
		calculateNow(after, false);
	}

	private void calculateNow(Runnable after, boolean keepWorkingConfirmed) {
		if (busy || savedAnalysisLookup != null || parent == null) {
			return;
		}
		if (!keepWorkingConfirmed && reviewDirty && JOptionPane.showConfirmDialog(this,
				"Recalculate using these inputs and keep the working review decisions? Changed evidence requires revalidation.",
				"Recalculate", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) {
			return;
		}
		Consumer<Throwable> failed = keepWorkingConfirmed ? this::showSaveFailure : this::showCalculationFailure;
		try {
			Settings settings = currentSettings();
			Experiment exp = parent.expListComboLazy.getSelectedItem();
			if (exp == null || exp.getResultsDirectory() == null) {
				throw new IllegalArgumentException("Open an experiment first");
			}
			List<Source> selected = new ArrayList<>(calculationInputs.getSelectedValuesList());
			if (selected.isEmpty()) {
				throw new IllegalArgumentException("Select at least one calculation input");
			}
			Path results = Paths.get(exp.getResultsDirectory());
			if (keepWorkingConfirmed && !Objects.equals(resultsDirectory, results)) {
				throw new IllegalStateException("Select the original experiment before saving these review decisions.");
			}
			Set<Source> requested = new LinkedHashSet<>(selected);
			requested.addAll(evidenceInputs.getSelectedValuesList());
			Map<String, Decision> working = new LinkedHashMap<>(decisions);
			boolean reuseWorking = result != null && Objects.equals(resultsDirectory, results);
			Map<String, Map<Source, Calibration>> workingCalibrations = new LinkedHashMap<>();
			calibrations.forEach((spot, levels) -> workingCalibrations.put(spot, new LinkedHashMap<>(levels)));
			task("Calculating from primary evidence...", () -> {
				Path bin = calculationBin(results, selected, requested);
				SpotSecondaryInputLoader.Loaded input = SpotSecondaryInputLoader.load(exp, results, bin,
						new ArrayList<>(requested));
				SpotSecondaryInputLoader.verifySampling(results, selected, input);
				Result saved = reuseWorking ? null : SpotSecondaryStore.read(results);
				String onDiskFingerprint = reuseWorking ? savedInputFingerprint
						: saved == null ? null : saved.descriptor.inputFingerprint;
				List<ArchivedDecision> history = reuseWorking ? result.decisionHistory : new ArrayList<>();
				if (saved != null) {
					working.putAll(saved.decisions);
					history = saved.decisionHistory;
					saved.calibrations.forEach((spot, levels) -> workingCalibrations.put(spot, new LinkedHashMap<>(levels)));
				}
				SpotConsumptionBatch.initializeCalibrations(input.inputs, workingCalibrations);
				Prepared calculation = SpotSecondaryCalculator.prepare(input.inputs, selected, settings);
				Result calculated = calculation.result(working, history);
				return () -> {
					experiment = exp;
					calibrations.clear();
					calibrations.putAll(workingCalibrations);
					resultsDirectory = results;
					binDirectory = bin;
					setLoadedInputs(input);
					reviewedSpot = null;
					calculationData = input.inputs;
					prepared = calculation;
					reviewInputsCurrent = true;
					savedReviewStatus.setToolTipText(null);
					result = calculated;
					lastAppliedReview.setVisible(false);
					partialProposals.clear();
					changedEvidence = null;
					usedSources = selected;
					usedSettings = settings;
					decisions.clear();
					decisions.putAll(working);
					savedInputFingerprint = onDiskFingerprint;
					updateCalculationSaveState();
					if (reviewFilter.getSelectedIndex() == PARTIAL_PROPOSALS_FILTER)
						reviewFilter.setSelectedIndex(REQUIRED_FILTER);
					else refreshRows();
					if (!input.warnings.isEmpty()) {
						explanation.setText(String.join("\n", input.warnings));
					}
					if (aggregateFrame != null && aggregateFrame.isVisible()) {
						updateAggregateChart();
					}
					if (after != null) {
						after.run();
					}
				};
			}, failed);
		} catch (Exception e) {
			failed.accept(e);
		}
	}

	private static Path calculationBin(Path results, List<Source> selected, Set<Source> requested) throws java.io.IOException {
		if (selected.stream().anyMatch(s -> s.method.isKymographDerived()))
			return SpotSecondaryInputLoader.matchingBin(results, selected);
		try {
			return SpotSecondaryInputLoader.matchingBin(results, requested);
		} catch (SpotSecondaryInputLoader.SamplingMismatch missingDisplayEvidence) {
			// Display-only selections must not prevent an image-only calculation.
			requested.removeIf(s -> s.method.isKymographDerived());
			return null;
		}
	}

	private void previewWorkload() {
		if (busy || result == null || !reviewInputsCurrent || !usedSources.equals(calculationInputs.getSelectedValuesList())) {
			return;
		}
		SpotReviewWorkloadPreview workload = new SpotReviewWorkloadPreview(this, result, calculationData);
		Result candidate = workload.show();
		if (candidate == null) {
			return;
		}
		result = candidate;
		lastAppliedReview.setVisible(false);
		partialProposals.clear();
		prepared = workload.acceptedCalculation();
		usedSettings = candidate.descriptor.settings;
		workload.copyAppliedThresholds(intactPercent, emptyPercent, confirmations);
		if (reviewFilter.getSelectedIndex() == PARTIAL_PROPOSALS_FILTER) reviewFilter.setSelectedIndex(REQUIRED_FILTER);
		updateCalculationSaveState();
		refreshRows();
		selectRow();
		if (aggregateFrame != null && aggregateFrame.isVisible()) {
			updateAggregateChart();
		}
	}

	private void previewPartialProposals() {
		if (!canReview() || !usedSources.contains(SpotSecondaryInputLoader.FILTER)) return;
		Result snapshot = result;
		List<Input> inputs = calculationData;
		double[] clock = cameraClock();
		if (clock.length < 2) {
			summary.setText("Partial proposals need recorded camera frames.");
			return;
		}
		Map<String, Calibration> levels = new LinkedHashMap<>();
		calibrations.forEach((spot, sources) -> levels.put(spot, sources.get(SpotSecondaryInputLoader.FILTER)));
		task("Looking for single drops to a partial plateau...", () -> {
			Map<String, PartialConsumptionProposal> suggestions = new LinkedHashMap<>();
			Map<String, Input> bySpot = new LinkedHashMap<>();
			for (Input input : inputs) bySpot.put(input.spot.getName(), input);
			for (Fraction fraction : snapshot.fractions) {
				if (fraction.review != Review.REQUIRED || fraction.excluded || snapshot.decisions.containsKey(fraction.spot))
					continue;
				Input input = bySpot.get(fraction.spot);
				if (input == null || input.spot.isConsumedBeforeRecording()
						|| input.spot.getProperties().getConsumptionEvent() != null || fraction.times.length == 0) continue;
				if (fraction.times[0] < clock[0] || fraction.times[fraction.times.length - 1] > clock[clock.length - 1])
					continue;
				PartialConsumptionProposal proposal = PartialConsumptionProposal.suggest(
						input.primary.get(SpotSecondaryInputLoader.FILTER), levels.get(fraction.spot), clock,
						snapshot.descriptor.settings);
				if (proposal != null && fraction.times[0] < clock[proposal.firstConsumedFrame]
						&& fraction.times[fraction.times.length - 1] >= clock[proposal.firstConsumedFrame])
					suggestions.put(fraction.spot, proposal);
			}
			return () -> {
				if (!recipeCurrent()) return;
				partialProposals.clear();
				partialProposals.putAll(suggestions);
				if (suggestions.isEmpty()) {
					if (reviewFilter.getSelectedIndex() == PARTIAL_PROPOSALS_FILTER)
						reviewFilter.setSelectedIndex(REQUIRED_FILTER);
					summary.setText("No single-drop partial proposals met the preview criteria.");
				} else {
					if (reviewFilter.getSelectedIndex() == PARTIAL_PROPOSALS_FILTER) refreshRows();
					else reviewFilter.setSelectedIndex(PARTIAL_PROPOSALS_FILTER);
					showEvidence();
				}
			};
		});
	}

	private void refreshRows() {
		refreshRows(-1);
	}

	private void refreshRows(int fallbackViewRow) {
		refreshingRows = true;
		try {
			rebuildReviewRows(fallbackViewRow);
		} finally {
			refreshingRows = false;
		}
	}

	private void rebuildReviewRows(int fallbackViewRow) {
		String selected = selectedName();
		tableModel.setRowCount(0);
		if (result == null) {
			publishBrowsableSpots();
			refreshActions();
			return;
		}
		int required = 0;
		int optional = 0;
		int anomalies = 0;
		int awaitingConfirmation = 0;
		for (Fraction fraction : result.fractions) {
			if (fraction.review == Review.REQUIRED) {
				required++;
			}
			if (fraction.review == Review.OPTIONAL) {
				optional++;
			}
			if (fraction.review == Review.CONTROL_ANOMALY) anomalies++;
			if (awaitsConfirmation(decisions.get(fraction.spot))) {
				awaitingConfirmation++;
			}
			if (!matchesReviewFilter(fraction)) {
				continue;
			}
			PartialConsumptionProposal proposal = partialProposals.get(fraction.spot);
			String note = proposal == null ? fraction.explanation : proposal.description() + ". " + fraction.explanation;
			tableModel.addRow(new Object[] { fraction.spot, fraction.cage, fraction.review, finalConsumed(fraction), note });
		}
		publishBrowsableSpots();
		summary.setText((binDirectory != null && usedSources.stream().anyMatch(s -> s.method.isKymographDerived())
				? binDirectory.getFileName() + " | " : "")
				+ result.fractions.size() + " spots | " + required + " required | " + optional + " optional | "
				+ (anomalies == 0 ? "" : anomalies + " control anomalies | ")
				+ (awaitingConfirmation == 0 ? "" : awaitingConfirmation + " prior decisions to confirm | ")
				+ (partialProposals.isEmpty() ? "" : partialProposals.size() + " partial proposals | ")
				+ saveStatus() + " | " + result.descriptor.policy
				+ (reviewInputsCurrent ? "" : " | Calculate before editing"));
		if (tableModel.getRowCount() > 0) {
			int view = fallbackViewRow < 0 ? reviewTable.convertRowIndexToView(0)
					: Math.min(fallbackViewRow, reviewTable.getRowCount() - 1);
			for (int i = 0; i < tableModel.getRowCount(); i++) {
				if (Objects.equals(tableModel.getValueAt(i, 0), selected)) {
					view = reviewTable.convertRowIndexToView(i);
					break;
				}
			}
			reviewTable.setRowSelectionInterval(view, view);
			if (fallbackViewRow >= 0) {
				reviewTable.scrollRectToVisible(reviewTable.getCellRect(view, 0, true));
			}
		}
		refreshActions();
	}

	private void publishBrowsableSpots() {
		List<String> names = new ArrayList<>();
		for (int view = 0; view < reviewTable.getRowCount(); view++) {
			int model = reviewTable.convertRowIndexToModel(view);
			names.add((String) tableModel.getValueAt(model, 0));
		}
		manualFraction.setBrowsableSpots(names);
	}

	private static Object finalConsumed(Fraction fraction) {
		if (fraction.excluded) return "Excluded";
		double[] consumed = fraction.consumed;
		double last = consumed.length == 0 ? Double.NaN : consumed[consumed.length - 1];
		if (Double.isFinite(last)) return last;
		return "Unknown";
	}

	private boolean matchesReviewFilter(Fraction fraction) {
		switch (reviewFilter.getSelectedIndex()) {
		case REQUIRED_FILTER:
			return fraction.review == Review.REQUIRED;
		case OPTIONAL_FILTER:
			return fraction.review == Review.OPTIONAL;
		case CONTROL_ANOMALIES_FILTER:
			return fraction.review == Review.CONTROL_ANOMALY;
		case MANUAL_PLATEAUS_FILTER:
			Decision decision = decisions.get(fraction.spot);
			return decision != null && decision.kind == DecisionKind.MANUAL_PLATEAU;
		case REVIEWED_SPOTS_FILTER:
			return decisions.containsKey(fraction.spot);
		case PARTIAL_PROPOSALS_FILTER:
			return partialProposals.containsKey(fraction.spot);
		default:
			return true;
		}
	}

	private void selectManualSpot(String name) {
		if (!busy && result != null) selectSpot(name);
	}

	private void selectSpot(String name) {
		for (int row = 0; row < tableModel.getRowCount(); row++) {
			if (Objects.equals(name, tableModel.getValueAt(row, 0))) {
				int view = reviewTable.convertRowIndexToView(row);
				reviewTable.setRowSelectionInterval(view, view);
				reviewTable.scrollRectToVisible(reviewTable.getCellRect(view, 0, true));
				return;
			}
		}
	}

	private String selectedName() {
		int row = reviewTable.getSelectedRow();
		if (row < 0) {
			return null;
		}
		return (String) tableModel.getValueAt(reviewTable.convertRowIndexToModel(row), 0);
	}

	private Fraction selectedFraction() {
		if (result == null || reviewTable.getSelectedRowCount() != 1) {
			return null;
		}
		String name = selectedName();
		for (Fraction fraction : result.fractions) {
			if (fraction.spot.equals(name)) {
				return fraction;
			}
		}
		return null;
	}

	private Input selectedInput() {
		if (loaded == null) {
			return null;
		}
		String name = selectedName();
		for (Input input : loaded.inputs) {
			if (input.spot.getName().equals(name)) {
				return input;
			}
		}
		return null;
	}

	private void selectRow() {
		int selectedCount = reviewTable.getSelectedRowCount();
		if (selectedCount > 1) {
			if (displayingDecision) {
				reason.setText("");
				displayingDecision = false;
			}
			explanation.setText(selectedCount + " spots selected. Choose No consumption throughout to review them together.");
			refreshActions();
			return;
		}
		Fraction fraction = selectedFraction();
		PartialConsumptionProposal proposal = fraction == null ? null : partialProposals.get(fraction.spot);
		String note = fraction == null ? "" : fraction.explanation;
		Decision decision = fraction == null ? null : decisions.get(fraction.spot);
		if (awaitsConfirmation(decision)) {
			note = "Final consumed shows the recalculated result. Check the evidence, then confirm or edit the prior decision.\n"
					+ note;
		}
		explanation.setText(proposal == null ? note : proposal.description() + ".\n" + note);
		if (decision != null) {
			decisionKind.setSelectedItem(decision.kind == DecisionKind.MANUAL_INTERVALS ? null : decision.kind);
			double[] clock = cameraClock();
			if (clock.length > 0 && (decision.kind == DecisionKind.MANUAL_PLATEAU
					|| decision.kind == DecisionKind.CONSUMED_FROM)) {
				frame.setValue(nearestCameraFrame(clock, decision.timeSeconds));
				if (decision.kind == DecisionKind.MANUAL_PLATEAU) {
					plateauEnd.setValue(nearestCameraFrame(clock, decision.endTimeSeconds));
				}
			}
			if (decision.kind == DecisionKind.MANUAL_PLATEAU) {
				consumed.setValue(1 - decision.remainingFraction);
			}
			reason.setText(decision.kind == DecisionKind.MANUAL_PLATEAU ? plateauComment(decision.reason) : decision.reason);
		} else if (displayingDecision || isPlateauDecision(decisionKind.getSelectedItem())) {
			decisionKind.setSelectedItem(DecisionKind.ACCEPT);
			consumed.setValue(0.90);
			reason.setText("");
		}
		displayingDecision = decision != null;
		if (fraction != null && evidenceFrame != null && evidenceFrame.isVisible()) {
			refreshEvidence();
		}
		refreshActions();
	}

	private static String plateauComment(String note) {
		if (!note.startsWith("Manual plateau: ")) {
			return note;
		}
		int separator = note.indexOf(". ");
		int calibration = note.lastIndexOf("\nGuide calibration: ");
		return separator < 0 || calibration >= 0 && separator >= calibration ? ""
				: note.substring(separator + 2, calibration >= 0 ? calibration : note.length());
	}

	private void applyDecision() {
		if (!canReview()) {
			return;
		}
		DecisionKind kind = (DecisionKind) decisionKind.getSelectedItem();
		if (kind == null) return;
		int[] selectedRows = reviewTable.getSelectedRows();
		if (selectedRows.length > 1) {
			if (kind != DecisionKind.INTACT) return;
			Set<String> selectedSpots = new LinkedHashSet<>();
			for (int row : selectedRows) {
				selectedSpots.add((String) tableModel.getValueAt(reviewTable.convertRowIndexToModel(row), 0));
			}
			Decision intact = new Decision(kind, 0, reviewReason(kind, 0, reason.getText()),
					result.descriptor.inputFingerprint);
			recalculateDecisions(selectedSpots, intact);
			return;
		}
		Fraction fraction = selectedFraction();
		if (fraction == null) return;
		try {
			if (kind == DecisionKind.ACCEPT && fraction.review == Review.REQUIRED) {
				throw new IllegalArgumentException(
						"Resolve the quantity explicitly, or keep it unknown; approving a missing value cannot make it known");
			}
			boolean plateau = isPlateauDecision(kind);
			boolean timed = plateau || kind == DecisionKind.CONSUMED_FROM;
			if (timed) {
				frame.commitEdit();
			}
			int frameIndex = ((Number) frame.getValue()).intValue();
			double time = timed ? cameraTime(frameIndex) : 0;
			String note = reviewReason(kind, frameIndex, reason.getText());
			double level = Double.NaN;
			double end = Double.NaN;
			if (plateau) {
				consumed.commitEdit();
				double consumedFraction = ((Number) consumed.getValue()).doubleValue();
				if (!(consumedFraction >= 0 && consumedFraction <= 1)) {
					throw new IllegalArgumentException("The fraction consumed must be between 0 and 1. Check the plateau and Hmax levels.");
				}
				// Stored plateau decisions and signal calibration still use fraction remaining.
				level = 1 - consumedFraction;
				if (kind == DecisionKind.MANUAL_INTERVALS) {
					String comment = reason.getText().trim();
					note = "Zero before camera frame " + frameIndex + ", then " + consumedFraction + " consumed through the end"
							+ (comment.isEmpty() ? "" : ". " + comment);
					Decision decision = new Decision(zeroThenPlateau(fraction.times, time, consumedFraction), note,
							result.descriptor.inputFingerprint);
					recalculateDecisions(fraction.spot, decision);
					return;
				}
				plateauEnd.commitEdit();
				int endFrame = ((Number) plateauEnd.getValue()).intValue();
				end = ManualFractionPanel.endOfFrame(cameraClock(), endFrame, fraction.times);
				if (end < time) {
					throw new IllegalArgumentException("The last plateau frame must be at or after the first");
				}
				int firstSample = Arrays.binarySearch(fraction.times, time);
				if (firstSample < 0) {
					firstSample = -firstSample - 1;
				}
				if (firstSample == fraction.times.length || fraction.times[firstSample] > end) {
					throw new IllegalArgumentException("Choose a plateau interval containing a calculated sample");
				}
				note = "Manual plateau: " + consumedFraction + " consumed, camera frames " + frameIndex + " to " + endFrame
						+ (reason.getText().trim().isEmpty() ? "" : ". " + reason.getText().trim());
				Decision previous = decisions.get(fraction.spot);
				if (previous != null && previous.kind == DecisionKind.MANUAL_PLATEAU
						&& Math.abs(previous.remainingFraction - level) < 1e-12) {
					String marker = "\nGuide calibration: ";
					int start = previous.reason.lastIndexOf(marker);
					if (start >= 0) {
						note += previous.reason.substring(start);
					}
				}
			}
			recalculateDecisions(fraction.spot, new Decision(kind, time, note, result.descriptor.inputFingerprint, level, end));
		} catch (Exception e) {
			error(e);
		}
	}

	static List<ManualInterval> zeroThenPlateau(double[] times, double start, double consumed) {
		int first = Arrays.binarySearch(times, start);
		if (first < 0) first = -first - 1;
		if (first == times.length) {
			throw new IllegalArgumentException("Choose a start frame at or before the last calculated sample");
		}
		List<ManualInterval> intervals = new ArrayList<>(2);
		if (first > 0) intervals.add(new ManualInterval(times[0], times[first - 1], 0));
		intervals.add(new ManualInterval(start, times[times.length - 1], consumed));
		return intervals;
	}

	private void editManualIntervals(boolean applyIntervals) {
		Fraction fraction = selectedFraction();
		if (fraction == null || !canReview()) return;
		try {
			Decision candidate = manualFraction.decision(result.descriptor.inputFingerprint);
			if (applyIntervals) {
				recalculateDecisions(Collections.singleton(fraction.spot), candidate,
						() -> manualFraction.markIntervalsApplied(fraction.spot));
				return;
			}
			int revision = manualFraction.revision();
			task("Previewing manual fraction intervals...", () -> {
				Prepared calculation = prepareForReview();
				Fraction updated = calculation.reviewSpot(fraction.spot, candidate);
				return () -> {
					prepared = calculation;
					if (Objects.equals(selectedName(), fraction.spot) && manualFraction.revision() == revision) {
						manualFraction.showChart(updated, "Preview only. Click Apply intervals, then 3. Save in the calculation window.");
					}
					summary.setText("Manual fraction preview complete. " + saveStatus() + ".");
				};
			});
		} catch (IllegalArgumentException ex) {
			manualFraction.showStatus(ex.getMessage());
		}
	}

	private void removeDecision() {
		String name = selectedName();
		if (name != null && canReview() && decisions.containsKey(name)) {
			recalculateDecisions(name, null);
		}
	}

	private boolean awaitsConfirmation(Decision decision) {
		return decision != null && result != null && !decision.fingerprint.equals(result.descriptor.inputFingerprint);
	}

	private void confirmSelectedDecision() {
		String name = selectedName();
		Decision decision = decisions.get(name);
		if (canReview() && awaitsConfirmation(decision)) {
			recalculateDecisions(name, decision.confirmedFor(result.descriptor.inputFingerprint));
		}
	}

	private void recalculateDecisions(String editedSpot, Decision editedDecision) {
		recalculateDecisions(Collections.singleton(editedSpot), editedDecision);
	}

	private void recalculateDecisions(Set<String> editedSpots, Decision editedDecision) {
		recalculateDecisions(editedSpots, editedDecision, null);
	}

	private void recalculateDecisions(Set<String> editedSpots, Decision editedDecision, Runnable after) {
		String singleSpot = editedSpots.size() == 1 ? editedSpots.iterator().next() : null;
		int selectedRow = reviewTable.getSelectedRow();
		Map<String, Decision> copy = new LinkedHashMap<>(decisions);
		List<ArchivedDecision> history = new ArrayList<>(result.decisionHistory);
		Instant now = Instant.now();
		for (String spot : editedSpots) {
			Decision previous = editedDecision == null ? copy.remove(spot) : copy.put(spot, editedDecision);
			if (previous != null) {
				history.add(new ArchivedDecision(spot, previous, now, editedDecision == null));
			}
		}
		Result current = result;
		task("Applying review decisions...", () -> {
			Prepared calculation = prepareForReview();
			List<Fraction> fractions = new ArrayList<>(current.fractions);
			fractions.replaceAll(fraction -> editedSpots.contains(fraction.spot)
					? calculation.reviewSpot(fraction.spot, editedDecision) : fraction);
			Result next = new Result(current.descriptor, fractions, copy, history);
			return () -> {
				prepared = calculation;
				result = next;
				decisions.clear();
				decisions.putAll(copy);
				partialProposals.keySet().removeAll(editedSpots);
				dirty = true;
				reviewDirty = true;
				int filter = reviewFilter.getSelectedIndex();
				boolean reviewingProposals = filter == PARTIAL_PROPOSALS_FILTER;
				if (reviewingProposals && partialProposals.isEmpty()) {
					reviewFilter.setSelectedIndex(REQUIRED_FILTER);
				} else if (reviewingProposals || filter == REQUIRED_FILTER || filter == OPTIONAL_FILTER) {
					// If the edited spot leaves the queue, the next spot takes its place.
					refreshRows(selectedRow);
				} else if (singleSpot != null && editedDecision != null
						&& next.fractions.stream().anyMatch(f -> f.spot.equals(singleSpot) && !matchesReviewFilter(f))) {
					reviewFilter.setSelectedIndex(editedDecision.kind == DecisionKind.MANUAL_PLATEAU
							? MANUAL_PLATEAUS_FILTER : REVIEWED_SPOTS_FILTER);
				} else {
					refreshRows();
				}
				lastAppliedReview.setVisible(editedDecision != null);
				if (editedDecision != null && singleSpot != null) {
					next.fractions.stream().filter(fraction -> fraction.spot.equals(singleSpot)).findFirst()
							.ifPresent(fraction -> {
								Object finalValue = finalConsumed(fraction);
								String message = singleSpot + " applied. Final consumed " + finalValue + ".";
								if ("Unknown".equals(finalValue) && isPlateauDecision(editedDecision.kind))
									message += " Set a level through the last frame to specify the final value.";
								else if (fraction.review == Review.REQUIRED)
									message += " This spot still requires review.";
								lastAppliedReview.setText(message);
							});
				} else if (editedDecision != null) {
					lastAppliedReview.setText("Applied the review decision to " + editedSpots.size() + " spots.");
				}
				if (singleSpot != null && editedDecision != null && (!reviewingProposals || Objects.equals(selectedName(), singleSpot))) {
					selectSpot(singleSpot);
					if (editedDecision.kind == DecisionKind.MANUAL_INTERVALS && Objects.equals(selectedName(), singleSpot)) {
						manualFraction.showStatus("Intervals applied. Click 3. Save in the calculation window to write them to disk.");
					}
				}
				if (aggregateFrame != null && aggregateFrame.isVisible()) {
					updateAggregateChart();
				}
				if (after != null) after.run();
			};
		});
	}

	private Prepared prepareForReview() {
		return prepared != null ? prepared : SpotSecondaryCalculator.prepare(calculationData, usedSources, usedSettings);
	}

	private void showDecisionHistory() {
		if (result == null) {
			return;
		}
		StringBuilder text = new StringBuilder("Current decisions\n\n");
		if (result.decisions.isEmpty()) {
			text.append("None\n");
		}
		result.decisions.forEach((spot, decision) -> appendDecision(text, spot, decision, ""));
		text.append("\nReplaced or removed decisions (newest first)\n\n");
		if (result.decisionHistory.isEmpty()) {
			text.append("None\n");
		}
		for (int index = result.decisionHistory.size() - 1; index >= 0; index--) {
			ArchivedDecision entry = result.decisionHistory.get(index);
			appendDecision(text, entry.spot, entry.decision,
					(entry.removed ? "Removed " : "Replaced ") + entry.archivedAt + "\n");
		}
		JTextArea details = new JTextArea(text.toString(), 22, 75);
		details.setEditable(false);
		details.setLineWrap(true);
		details.setWrapStyleWord(true);
		details.setCaretPosition(0);
		JOptionPane.showMessageDialog(this, new JScrollPane(details), "Review decision history", JOptionPane.PLAIN_MESSAGE);
	}

	private static void appendDecision(StringBuilder text, String spot, Decision decision, String status) {
		text.append(spot).append(" — ").append(decisionLabel(decision.kind)).append('\n').append(status);
		if (decision.kind == DecisionKind.MANUAL_PLATEAU) {
			text.append(1 - decision.remainingFraction).append(" consumed, ").append(decision.timeSeconds).append("–")
					.append(decision.endTimeSeconds).append(" s\n");
		} else if (decision.kind == DecisionKind.MANUAL_INTERVALS) {
			for (ManualInterval interval : decision.intervals)
				text.append(interval.start).append(" to ").append(interval.end).append(" s, ")
						.append(interval.consumed).append(" consumed\n");
		} else if (decision.kind == DecisionKind.CONSUMED_FROM) {
			text.append("First consumed at ").append(decision.timeSeconds).append(" s\n");
		}
		text.append(decision.reason).append("\n\n");
	}

	private void saveNow(Runnable after) {
		if (result == null || busy || savedAnalysisLookup != null) {
			return;
		}
		if (hasPendingManualIntervals()) {
			if (!canReview()) {
				showSaveFailure("Calculate from the current inputs before applying these interval edits.");
				return;
			}
			try {
				Decision candidate = manualFraction.decision(result.descriptor.inputFingerprint);
				String spot = selectedName();
				recalculateDecisions(Collections.singleton(spot), candidate, () -> {
					manualFraction.markIntervalsApplied(spot);
					saveAppliedResults(after);
				});
			} catch (IllegalArgumentException ex) {
				manualFraction.showStatus(ex.getMessage());
				error(ex);
			}
			return;
		}
		saveAppliedResults(after);
	}

	private void saveAppliedResults(Runnable after) {
		if (!dirty) {
			if (after != null) after.run();
			return;
		}
		String blocked = saveRecalculationReason();
		if (blocked != null) {
			offerRecalculation(blocked, after);
			return;
		}
		writeSnapshot(after, true);
	}

	private String saveRecalculationReason() {
		if (changedEvidence != null) return changedEvidence.getMessage();
		return recipeCurrent() ? null : "Calculation inputs or rules changed. Recalculate before saving.";
	}

	private void offerRecalculation(String reason, Runnable after) {
		String cancel = "Keep reviewing";
		int choice = JOptionPane.showOptionDialog(this,
				reason + "\nRecalculation keeps your working decisions. Changed evidence may require revalidation.",
				"Save secondary measurements", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
				null, new String[] { "Recalculate and save", cancel }, cancel);
		if (choice == 0) recalculateAndSave(after);
	}

	private void recalculateAndSave(Runnable after) {
		calculateNow(() -> writeSnapshot(after, false), true);
	}

	private void writeSnapshot(Runnable after, boolean offerRecovery) {
		if (!dirty) {
			if (after != null) after.run();
			return;
		}
		if (!recipeCurrent()) {
			showSaveFailure(saveRecalculationReason());
			return;
		}
		long unresolved = result.fractions.stream().filter(fraction -> fraction.review == Review.REQUIRED).count();
		if (unresolved > 0) {
			long awaitingConfirmation = result.fractions.stream()
					.filter(fraction -> awaitsConfirmation(result.decisions.get(fraction.spot))).count();
			long editedButRequired = result.fractions.stream().filter(fraction -> fraction.review == Review.REQUIRED)
					.map(fraction -> result.decisions.get(fraction.spot))
					.filter(decision -> isPlateauDecision(decision == null ? null : decision.kind)
							&& !awaitsConfirmation(decision)).count();
			if (!confirmUnresolvedSave(unresolved, awaitingConfirmation, editedButRequired)) return;
		}
		Result snapshot = new Result(result.descriptor, result.fractions, result.decisions, result.decisionHistory, calibrations);
		Path directory = resultsDirectory;
		task("Saving secondary measurements...", () -> {
			SpotSecondaryStore.write(directory, snapshot);
			return () -> {
				dirty = false;
				reviewDirty = false;
				savedInputFingerprint = snapshot.descriptor.inputFingerprint;
				if (after != null) {
					after.run();
				} else {
					showSavedReview(snapshot.decisions.size(), snapshot.decisionHistory.size());
					refreshRows();
					summary.setText(summary.getText() + " | " + SpotSecondaryStore.FILENAME);
					showSavedExperimentAggregates();
				}
			};
		}, failure -> {
			if (failure instanceof PrimaryEvidenceChangedException) {
				changedEvidence = (PrimaryEvidenceChangedException) failure;
				if (offerRecovery) {
					summary.setText("Save failed. Recalculate from current primary evidence.");
					offerRecalculation(changedEvidence.getMessage(), after);
					return;
				}
			}
			showSaveFailure(failure);
		});
	}

	private boolean confirmUnresolvedSave(long unresolved, long awaitingConfirmation, long editedButRequired) {
		String message = unresolved + " spots still require review.";
		if (editedButRequired > 0) {
			message += "\n" + editedButRequired + " still need review after interval edits.";
		}
		if (awaitingConfirmation > 0) {
			message += "\n" + awaitingConfirmation + " prior decisions still need confirmation. "
					+ "Saving retains them and uses the recalculated results for those spots.";
		}
		if (savedInputFingerprint != null && !reviewDirty) {
			String keep = "Keep saved results";
			int choice = JOptionPane.showOptionDialog(this,
					"The recalculation used different inputs or rules from the saved calculation.\n" + message,
					"Replace saved consumption results", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE,
					null, new String[] { keep, "Overwrite saved results" }, keep);
			if (choice == 0) loadSavedAnalysis(experiment);
			return choice == 1;
		}
		return JOptionPane.showConfirmDialog(this, message + "\nSave the current results?", "Save secondary measurements",
				JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
	}

	private void showCalculationFailure(Throwable failure) {
		String reason = failure.getMessage();
		if (reason == null || reason.trim().isEmpty()) reason = failure.toString();
		summary.setText("Calculation failed. " + reason.split("\\R", 2)[0]);
		JTextArea details = new JTextArea(reason, 9, 55);
		details.setEditable(false);
		details.setLineWrap(true);
		details.setWrapStyleWord(true);
		details.setCaretPosition(0);
		JOptionPane.showMessageDialog(this, new JScrollPane(details),
				"Spot consumption calculation failed", JOptionPane.ERROR_MESSAGE);
	}

	private void showSaveFailure(Throwable failure) {
		showSaveFailure(failure.getMessage() == null ? failure.toString() : failure.getMessage());
	}

	private void showSaveFailure(String reason) {
		summary.setText("Save failed. " + reason.split("\n", 2)[0]);
		JOptionPane.showMessageDialog(this, reason + "\nThe calculation window still holds your edits.",
				"Save failed", JOptionPane.ERROR_MESSAGE);
	}

	private void showEvidence() {
		if (result == null || selectedInput() == null || busy) {
			return;
		}
		List<Source> displayed = new ArrayList<>(evidenceInputs.getSelectedValuesList());
		if (!loaded.requestedSources.containsAll(displayed)) {
			Set<Source> requested = new LinkedHashSet<>(loaded.requestedSources);
			requested.addAll(displayed);
			task("Loading display evidence; calculation is unchanged...", () -> {
				Path bin = SpotSecondaryInputLoader.matchingBin(resultsDirectory, requested);
				SpotSecondaryInputLoader.Loaded more = SpotSecondaryInputLoader.load(experiment, resultsDirectory,
						bin, new ArrayList<>(requested));
				return () -> {
					setLoadedInputs(more);
					openEvidenceFrame();
				};
			});
		} else {
			openEvidenceFrame();
		}
	}

	private void openEvidenceFrame() {
		if (evidenceFrame == null || !evidenceFrame.isVisible()) {
			evidenceFrame = new IcyFrame("Spot evidence - manual fraction", true, true, true, true);
			evidenceFrame.setLayout(new BorderLayout());
			IcyFrame openedFrame = evidenceFrame;
			evidenceFrame.addFrameListener(new IcyFrameAdapter() {
				@Override public void icyFrameClosed(IcyFrameEvent e) {
					if (evidenceFrame == openedFrame) {
						evidenceFrame = null;
						reviewedSpot = null;
						requestKymograph(null);
						listenForCameraFrames(null);
					}
				}
			});
			evidenceFrame.add(manualFraction, BorderLayout.CENTER);
			evidenceFrame.setSize(1050, 780);
			evidenceFrame.addToDesktopPane();
			evidenceFrame.center();
		}
		refreshEvidence();
		evidenceFrame.setVisible(true);
		listenForCameraFrames(experiment == null || experiment.getSeqCamData() == null
				? null : experiment.getSeqCamData().getSequence());
		evidenceFrame.requestFocus();
	}

	private void refreshEvidence() {
		Input input = selectedInput();
		Fraction fraction = selectedFraction();
		if (input == null || fraction == null) {
			return;
		}
		double[] clock = cameraClock();
		Decision decision = decisions.get(fraction.spot);
		manualFraction.showSpot(input, fraction, decision, clock);
		requestKymograph(loaded.strips.get(fraction.spot));
		boolean spotChanged = !Objects.equals(reviewedSpot, fraction.spot);
		reviewedSpot = fraction.spot;
		if (awaitsConfirmation(decision)) {
			manualFraction.showStatus(decision.kind == DecisionKind.MANUAL_INTERVALS
					|| decision.kind == DecisionKind.MANUAL_PLATEAU
					? "Prior intervals await confirmation. Check the kymograph, or click Preview intervals to see their effect."
					: "Check the evidence before confirming the prior decision.");
		}
		PartialConsumptionProposal proposal = reviewFilter.getSelectedIndex() == PARTIAL_PROPOSALS_FILTER && recipeCurrent()
				? partialProposals.get(fraction.spot) : null;
		boolean showingProposal = proposal != null && manualFraction.showPartialProposal(proposal);
		if (showingProposal) {
			manualFraction.showStatus(
					proposal.description() + ". Check the boundary and level, then click Apply intervals.");
		}
		boolean timed = isPlateauDecision(decisionKind.getSelectedItem())
				|| decisionKind.getSelectedItem() == DecisionKind.CONSUMED_FROM;
		if (showingProposal) {
			moveToSeconds(clock[proposal.firstConsumedFrame], manualFraction.autoSeekCamera());
		} else if (spotChanged) {
			if (!timed) {
				moveToSeconds(firstRelevantTime(fraction), manualFraction.autoSeekCamera());
			} else {
				int start = ((Number) frame.getValue()).intValue();
				if (start < clock.length) {
					moveToSeconds(clock[start], manualFraction.autoSeekCamera());
				}
			}
		}
		// Reviewing another spot can refresh or replace the camera viewer.
		listenForCameraFrames(experiment == null || experiment.getSeqCamData() == null
				? null : experiment.getSeqCamData().getSequence());
		manualFraction.revealFrame();
	}

	private void requestKymograph(Strip strip) {
		if (requestedStrip == strip) return;
		requestedStrip = strip;
		manualFraction.setKymograph(null, null);
		loadRequestedKymograph();
	}

	private void loadRequestedKymograph() {
		if (stripLoader != null || requestedStrip == null) return;
		Strip strip = requestedStrip;
		stripLoader = new SwingWorker<BufferedImage, Void>() {
			@Override protected BufferedImage doInBackground() throws Exception {
				return strip.read();
			}

			@Override protected void done() {
				stripLoader = null;
				if (requestedStrip != strip) {
					loadRequestedKymograph();
					return;
				}
				try {
					manualFraction.setKymograph(get(), strip.times());
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				} catch (java.util.concurrent.ExecutionException e) {
					manualFraction.showStatus("Cannot load kymograph. " + e.getCause().getMessage());
				}
			}
		};
		stripLoader.execute();
	}

	private static double firstRelevantTime(Fraction fraction) {
		for (int i = 0; i < fraction.times.length; i++) {
			if ((fraction.flags[i] & (SpotSecondaryMeasurements.UNKNOWN | SpotSecondaryMeasurements.CONFLICT)) != 0) {
				return fraction.times[i];
			}
		}
		return fraction.times.length == 0 ? 0 : fraction.times[0];
	}

	private void showSavedExperimentAggregates() {
		if (parent == null || parent.dlgMeasure == null || parent.dlgMeasure.chartsPanel == null || experiment == null)
			return;
		parent.dlgMeasure.chartsPanel.showExperimentAggregates(experiment);
	}

	private void showAggregates() {
		if (result == null) {
			return;
		}
		updateAggregateChart();
		if (aggregateFrame == null || !aggregateFrame.isVisible()) {
			aggregateFrame = new IcyFrame("Secondary aggregate measurements", true, true, true, true);
			aggregateFrame.setLayout(new BorderLayout());
			aggregateFrame.add(aggregateChart);
			aggregateFrame.setSize(1050, 650);
			aggregateFrame.addToDesktopPane();
			aggregateFrame.center();
		}
		aggregateFrame.setVisible(true);
		aggregateFrame.requestFocus();
	}

	private void updateAggregateChart() {
		aggregateChart.setChart(SpotSecondaryCharts.aggregates(result.withInterpolatedGaps().aggregates,
				"Consumed quantity - complete sum, supported subtotal and bounds"));
	}

	private void setLoadedInputs(SpotSecondaryInputLoader.Loaded inputs) {
		loaded = inputs;
		controls = new NoFlyControls(experiment, inputs == null ? Collections.emptyList() : inputs.inputs);
		manualFraction.setControls(controls);
		if (inputs == null) {
			recordedCameraClock = new double[0];
			return;
		}
		for (Input input : inputs.inputs) {
			for (Map.Entry<Source, SpotMethodResult> entry : input.primary.entrySet()) {
				if (entry.getKey().method == SpotMeasurementMethod.FILTER) {
					recordedCameraClock = entry.getValue().getTimesSeconds();
					return;
				}
			}
		}
		long[] times = experiment.getCamImages_ms();
		recordedCameraClock = new double[times == null ? 0 : times.length];
		for (int i = 0; i < recordedCameraClock.length; i++) {
			recordedCameraClock[i] = times[i] / 1000.0;
		}
	}

	private double[] cameraClock() {
		if (loaded != null) return recordedCameraClock;
		long[] times = experiment == null ? null : experiment.getCamImages_ms();
		if (times == null) {
			return new double[0];
		}
		double[] seconds = new double[times.length];
		for (int i = 0; i < times.length; i++) {
			seconds[i] = times[i] / 1000.0;
		}
		return seconds;
	}

	private double cameraTime(int image) {
		double[] clock = cameraClock();
		if (image < 0 || image >= clock.length) {
			throw new IllegalArgumentException("Choose a frame on the recorded camera clock");
		}
		return clock[image];
	}

	private void goToFrame() {
		try {
			moveToSeconds(cameraTime(((Number) frame.getValue()).intValue()));
		} catch (Exception e) {
			error(e);
		}
	}

	private void moveToSeconds(double seconds) {
		moveToSeconds(seconds, true);
	}

	private void moveToSeconds(double seconds, boolean syncCamera) {
		if (experiment == null || selectedName() == null) {
			return;
		}
		double[] clock = cameraClock();
		if (clock.length == 0) {
			return;
		}
		int best = nearestCameraFrame(clock, seconds);
		frame.setValue(best);
		if (!syncCamera) return;
		Spot actual = experiment.getSpots().findSpotByName(selectedName());
		if (actual != null) {
			actual.setSpotCamDataT(best);
			SpotChartRoiFocus.moveViewerToSpotTAndSelectRoi(experiment.getSeqCamData(), actual);
			if (parent != null && parent.dlgSpots != null) {
				parent.dlgSpots.onMeasureChartSpotClicked(actual);
			}
		}
	}

	static int nearestCameraFrame(double[] clock, double seconds) {
		int best = 0;
		for (int i = 1; i < clock.length; i++) {
			if (Math.abs(clock[i] - seconds) < Math.abs(clock[best] - seconds)) {
				best = i;
			}
		}
		return best;
	}

	private void listenForCameraFrames(Sequence sequence) {
		if (cursorSequence != sequence) {
			if (cursorViewer != null) cursorViewer.removeListener(this);
			cursorViewer = null;
			if (cursorSequence != null) cursorSequence.removeListener(this);
			cursorSequence = sequence;
			if (sequence != null) sequence.addListener(this);
		}
		attachCameraViewer();
	}

	private void attachCameraViewer() {
		Viewer viewer = cursorSequence == null ? null : cursorSequence.getFirstViewer();
		if (viewer != cursorViewer) {
			if (cursorViewer != null) cursorViewer.removeListener(this);
			cursorViewer = viewer;
			if (viewer != null) viewer.addListener(this);
		}
		refreshCameraCursor();
	}

	private void refreshCameraCursor() {
		if (!SwingUtilities.isEventDispatchThread()) {
			SwingUtilities.invokeLater(this::refreshCameraCursor);
			return;
		}
		double[] clock = cameraClock();
		// Keep the review cursor usable even before a camera viewer is available.
		int image = cursorViewer != null ? cursorViewer.getPositionT()
				: experiment != null && evidenceFrame != null && evidenceFrame.isVisible()
						? ((Number) frame.getValue()).intValue() : -1;
		double minutes = image >= 0 && image < clock.length ? clock[image] / 60.0 : Double.NaN;
		manualFraction.showFrameMinutes(minutes);
	}

	private void seekCameraMinutes(double minutes) {
		attachCameraViewer();
		double[] clock = cameraClock();
		if (clock.length == 0) return;
		if (cursorViewer == null) {
			moveToSeconds(minutes * 60);
			listenForCameraFrames(experiment == null || experiment.getSeqCamData() == null
					? null : experiment.getSeqCamData().getSequence());
			return;
		}
		int image = nearestCameraFrame(clock, minutes * 60);
		Sequence sequence = cursorViewer.getSequence();
		if (sequence == null || sequence.getSizeT() <= 0) return;
		image = Math.min(image, sequence.getSizeT() - 1);
		if (image != cursorViewer.getPositionT()) cursorViewer.setPositionT(image);
		refreshCameraCursor();
	}

	@Override public void sequenceChanged(SequenceEvent event) {
		if (cursorViewer == null) attachCameraViewer();
	}

	@Override public void sequenceClosed(Sequence sequence) {
		if (sequence == cursorSequence) listenForCameraFrames(null);
	}

	@Override public void viewerChanged(ViewerEvent event) {
		if (event.getSource() == cursorViewer && event.getType() == ViewerEventType.POSITION_CHANGED
				&& event.getDim() == DimensionId.T) refreshCameraCursor();
	}

	@Override public void viewerClosed(Viewer viewer) {
		if (viewer != cursorViewer) return;
		viewer.removeListener(this);
		cursorViewer = null;
		refreshCameraCursor();
	}

	private interface Work {
		Runnable run() throws Exception;
	}

	private void task(String message, Work work) {
		task(message, work, this::error);
	}

	private void task(String message, Work work, Consumer<Throwable> failed) {
		busy = true;
		summary.setText(message);
		refreshActions();
		new SwingWorker<Runnable, Void>() {
			@Override
			protected Runnable doInBackground() throws Exception {
				return work.run();
			}

			@Override
			protected void done() {
				busy = false;
				try {
					get().run();
				} catch (Exception e) {
					failed.accept(e.getCause() == null ? e : e.getCause());
				}
				refreshActions();
			}
		}.execute();
	}

	private void refreshActions() {
		calculate.setEnabled(!busy && savedAnalysisLookup == null);
		batch.setEnabled(calculate.isEnabled());
		intactPercent.setEnabled(!busy);
		emptyPercent.setEnabled(!busy);
		confirmations.setEnabled(!busy);
		decisionHistory.setEnabled(!busy && result != null);
		preview.setEnabled(!busy && result != null && reviewInputsCurrent
				&& usedSources.equals(calculationInputs.getSelectedValuesList()));
		boolean editable = canReview();
		proposePartial.setEnabled(editable && usedSources.contains(SpotSecondaryInputLoader.FILTER));
		boolean needsSave = dirty || hasPendingManualIntervals();
		save.setEnabled(!busy && savedAnalysisLookup == null && result != null && needsSave);
		save.setText(!busy && result != null && !needsSave && recipeCurrent() ? "3. Saved" : "3. Save");
		boolean selected = !busy && selectedFraction() != null;
		inspect.setEnabled(selected && selectedInput() != null);
		evidence.setEnabled(inspect.isEnabled());
		goToFrameButton.setEnabled(selected);
		int selectedCount = reviewTable.getSelectedRowCount();
		apply.setText(selectedCount > 1 ? "Apply to " + selectedCount + " spots" : "Apply review decision");
		apply.setEnabled(editable && (selectedCount > 1
				? decisionKind.getSelectedItem() == DecisionKind.INTACT
				: selected && decisionKind.getSelectedItem() != null));
		boolean retainedDecision = selected && awaitsConfirmation(decisions.get(selectedName()));
		confirmRetainedDecision.setVisible(retainedDecision);
		confirmRetainedDecision.setEnabled(editable && retainedDecision);
		manualFraction.setActionsEnabled(selected && editable);
		manualFraction.setSpotNavigationEnabled(!busy && result != null);
		clearDecision.setEnabled(selected && editable);
		aggregates.setEnabled(!busy && result != null);
		calculationInputs.setEnabled(!busy && savedAnalysisLookup == null);
		evidenceInputs.setEnabled(!busy && savedAnalysisLookup == null);
	}

	private boolean hasPendingManualIntervals() {
		return reviewTable.getSelectedRowCount() == 1 && manualFraction.hasPendingIntervals(selectedName());
	}

	private boolean canReview() {
		return !busy && savedAnalysisLookup == null && result != null && reviewInputsCurrent && recipeCurrent();
	}

	private boolean recipeCurrent() {
		if (result == null) {
			return true;
		}
		return usedSources.equals(calculationInputs.getSelectedValuesList())
				&& Math.abs(usedSettings.intactRatio * 100 - ((Number) intactPercent.getValue()).doubleValue()) < 1e-10
				&& Math.abs(usedSettings.emptyRatio * 100 - ((Number) emptyPercent.getValue()).doubleValue()) < 1e-10
				&& usedSettings.confirmations == ((Number) confirmations.getValue()).intValue();
	}

	private String saveStatus() {
		if (reviewDirty) {
			return "Unsaved review decisions";
		}
		if (dirty) {
			return "Calculated (not saved)";
		}
		return "Saved";
	}

	private void updateCalculationSaveState() {
		dirty = reviewDirty || !Objects.equals(savedInputFingerprint, result.descriptor.inputFingerprint);
	}

	private void recipeChanged() {
		if (result != null && !busy) {
			if (recipeCurrent()) {
				summary.setText("Calculated recipe restored. " + saveStatus() + ".");
			} else {
				summary.setText("Calculation inputs or rules changed. Calculate again before saving or applying decisions.");
			}
		}
		refreshActions();
	}

	private void calibrationChanged() {
		dirty = true;
		reviewDirty = true;
		if (result != null) summary.setText("Calibration changed. Save to persist Hmin and Hmax.");
		refreshActions();
	}

	private void error(Throwable e) {
		summary.setText(e.getMessage() == null ? e.toString() : e.getMessage());
	}

	static String reviewReason(DecisionKind kind, int frameIndex, String enteredReason) {
		if (enteredReason != null && !enteredReason.trim().isEmpty()) {
			return enteredReason.trim();
		}
		String text = decisionLabel(kind);
		if (kind == DecisionKind.CONSUMED_FROM) {
			text += " (first consumed camera frame: " + frameIndex + "; T starts at 0)";
		}
		return text;
	}

	static String decisionLabel(DecisionKind kind) {
		switch (kind) {
		case ACCEPT:
			return "Accept supported proposal";
		case INTACT:
			return "No consumption throughout";
		case CONSUMED_FROM:
			return "Zero before this frame, then fully consumed";
		case MANUAL_PLATEAU:
			return "Set plateau level manually";
		case MANUAL_INTERVALS:
			return "Manual fraction intervals";
		case EXCLUDE:
			return "Exclude failed deposit";
		default:
			return "Keep unresolved values unknown";
		}
	}

	private static Source[] catalog() {
		return new Source[] { SpotSecondaryInputLoader.FILTER, SpotSecondaryInputLoader.KYMO,
				new Source(SpotMeasurementMethod.FILTER, "fly_pixel_excluded_signal"),
				new Source(SpotMeasurementMethod.COLOR, "grey_signal"),
				new Source(SpotMeasurementMethod.COLOR, "selected_area"),
				new Source(SpotMeasurementMethod.VERTICAL_LINE, "color_integral"),
				new Source(SpotMeasurementMethod.VERTICAL_LINE, "green_height"),
				new Source(SpotMeasurementMethod.X_LINES, "signal_fraction"),
				new Source(SpotMeasurementMethod.RIM_LINES, "signal_fraction") };
	}

	/** Timestamp-mapped strip sharing the evidence chart's plot bounds and time range. */
	static final class StripView extends JComponent {
		private static final long serialVersionUID = 1L;
		private final ChartPanel chart;
		BufferedImage image;
		double[] times;
		DoubleConsumer timePicked;
		private BooleanSupplier boundaryEditable = () -> false;
		private BooleanSupplier addingBoundary = () -> false;
		private DoubleConsumer boundaryAdded;
		private Set<Double> boundaries = Collections.emptySet();
		private double frameMinutes = Double.NaN;
		private int pressX;
		private Range pressedRange;
		private boolean dragged;

		StripView(ChartPanel chart) {
			this.chart = chart;
			setOpaque(true);
			setBackground(Color.WHITE);
			addMouseWheelListener(e -> {
				Rectangle2D area = plotArea();
				if (!insidePlot(e.getX(), area)) {
					return;
				}
				XYPlot plot = chart.getChart().getXYPlot();
				double anchor = plot.getDomainAxis().java2DToValue(e.getX(), area, plot.getDomainAxisEdge());
				double factor = Math.pow(1.25, e.getWheelRotation());
				Range range = plot.getDomainAxis().getRange();
				plot.getDomainAxis().setRange(anchor + (range.getLowerBound() - anchor) * factor,
						anchor + (range.getUpperBound() - anchor) * factor);
				repaint();
			});
			MouseAdapter mouse = new MouseAdapter() {
				@Override
				public void mousePressed(MouseEvent e) {
					pressedRange = null;
					dragged = false;
					if (SwingUtilities.isLeftMouseButton(e) && insidePlot(e.getX(), plotArea())) {
						pressX = e.getX();
						pressedRange = chart.getChart().getXYPlot().getDomainAxis().getRange();
					}
				}

				@Override
				public void mouseDragged(MouseEvent e) {
					Rectangle2D area = plotArea();
					if (pressedRange == null || area.getWidth() <= 0) {
						return;
					}
					if (Math.abs(e.getX() - pressX) > 3) {
						dragged = true;
					}
					if (!dragged) {
						return;
					}
					double offset = (pressX - e.getX()) * pressedRange.getLength() / area.getWidth();
					if (chart.getChart().getXYPlot().getDomainAxis().isInverted()) {
						offset = -offset;
					}
					chart.getChart().getXYPlot().getDomainAxis().setRange(pressedRange.getLowerBound() + offset,
							pressedRange.getUpperBound() + offset);
					repaint();
				}

				@Override
				public void mouseReleased(MouseEvent e) {
					pressedRange = null;
				}

				@Override
				public void mouseClicked(MouseEvent e) {
					int column = columnAt(e.getX());
					if (dragged || !SwingUtilities.isLeftMouseButton(e) || column < 0) return;
					if (boundaryEditable.getAsBoolean() && (e.isControlDown() || addingBoundary.getAsBoolean())) {
						boundaryAdded.accept(times[column] / 60);
					} else if (timePicked != null) {
						timePicked.accept(times[column]);
					}
				}
			};
			addMouseListener(mouse);
			addMouseMotionListener(mouse);
			setToolTipText("Shared elapsed-time axis. Mouse wheel: zoom; drag: pan; click: synchronize camera to this column");
		}

		void bindBoundaryPlacement(BooleanSupplier editable, BooleanSupplier adding, DoubleConsumer added) {
			boundaryEditable = editable;
			addingBoundary = adding;
			boundaryAdded = added;
			setToolTipText("Click to seek the camera. Ctrl+click to add a boundary. Scroll to zoom, or drag to pan.");
		}

		void showBoundaries(Set<Double> positions) {
			boundaries = positions;
			repaint();
		}

		void showFrameMinutes(double minutes) {
			frameMinutes = minutes;
			repaint();
		}

		void show(BufferedImage image, double[] times) {
			this.image = image;
			this.times = times;
			repaint();
		}

		@Override
		public Dimension getPreferredSize() {
			return new Dimension(400, 140);
		}

		Rectangle2D plotArea() {
			if (chart.getChart() == null) {
				return new Rectangle2D.Double();
			}
			PlotRenderingInfo info = chart.getChartRenderingInfo().getPlotInfo();
			// Use the last curve's actual data area, excluding both left and right value axes.
			if (info.getSubplotCount() > 0) {
				info = info.getSubplotInfo(info.getSubplotCount() - 1);
			}
			Rectangle2D data = info.getDataArea();
			if (data == null) {
				return new Rectangle2D.Double();
			}
			Point origin = SwingUtilities.convertPoint(chart, 0, 0, this);
			return new Rectangle2D.Double(origin.x + chart.getInsets().left + data.getX() * chart.getScaleX(), 0,
					data.getWidth() * chart.getScaleX(), getHeight());
		}

		private boolean insidePlot(double x, Rectangle2D area) {
			return area.getWidth() > 0 && x >= area.getMinX() && x <= area.getMaxX();
		}

		private int columnCount() {
			return image == null || times == null ? 0 : Math.min(image.getWidth(), times.length);
		}

		private double boundarySeconds(int edge) {
			int count = columnCount();
			if (count == 1) {
				return times[0] + (edge == 0 ? -.5 : .5);
			}
			if (edge == 0) {
				return times[0] - (times[1] - times[0]) / 2;
			}
			if (edge == count) {
				return times[count - 1] + (times[count - 1] - times[count - 2]) / 2;
			}
			return times[edge - 1] + (times[edge] - times[edge - 1]) / 2;
		}

		int columnAt(double x) {
			Rectangle2D area = plotArea();
			int count = columnCount();
			if (count == 0 || !insidePlot(x, area)) {
				return -1;
			}
			XYPlot plot = chart.getChart().getXYPlot();
			double seconds = 60 * plot.getDomainAxis().java2DToValue(x, area, plot.getDomainAxisEdge());
			if (seconds < boundarySeconds(0) || seconds > boundarySeconds(count)) {
				return -1;
			}
			int found = Arrays.binarySearch(times, 0, count, seconds);
			if (found >= 0) {
				return found;
			}
			int right = -found - 1;
			if (right == 0) {
				return 0;
			}
			if (right == count) {
				return count - 1;
			}
			return seconds < boundarySeconds(right) ? right - 1 : right;
		}

		@Override
		protected void paintComponent(Graphics g) {
			super.paintComponent(g);
			g.setColor(getBackground());
			g.fillRect(0, 0, getWidth(), getHeight());
			if (columnCount() == 0) {
				g.setColor(Color.DARK_GRAY);
				g.drawString("No spatial kymograph evidence loaded for this spot.", 10, 25);
				return;
			}
			Rectangle2D area = plotArea();
			if (area.getWidth() <= 0 || area.getHeight() <= 0) {
				return;
			}
			XYPlot plot = chart.getChart().getXYPlot();
			Graphics2D aligned = (Graphics2D) g.create();
			try {
				aligned.clip(area);
				for (int column = 0; column < columnCount(); column++) {
					int left = (int) Math.round(plot.getDomainAxis().valueToJava2D(boundarySeconds(column) / 60, area,
							plot.getDomainAxisEdge()));
					int right = (int) Math.round(plot.getDomainAxis().valueToJava2D(boundarySeconds(column + 1) / 60,
							area, plot.getDomainAxisEdge()));
					if (Math.max(left, right) < area.getMinX() || Math.min(left, right) > area.getMaxX()) {
						continue;
					}
					aligned.drawImage(image, left, 0, right, getHeight(), column, 0, column + 1, image.getHeight(),
							null);
				}
				if (Double.isFinite(frameMinutes)) {
					aligned.setColor(Color.BLACK);
					paintGuide(aligned, plot, area, frameMinutes);
				}
				aligned.setColor(FrameCursorChartPanel.BOUNDARY_COLOR);
				for (double minutes : boundaries) paintGuide(aligned, plot, area, minutes);
			} finally {
				aligned.dispose();
			}
		}

		private void paintGuide(Graphics2D graphics, XYPlot plot, Rectangle2D area, double minutes) {
			int x = (int) Math.round(plot.getDomainAxis().valueToJava2D(minutes, area, plot.getDomainAxisEdge()));
			graphics.drawLine(x, 0, x, getHeight());
		}
	}
}
