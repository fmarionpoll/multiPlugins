package plugins.fmp.multiSPOTS.dlg.fractions;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.ItemSelectable;
import java.awt.event.ItemEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;

import javax.swing.BorderFactory;
import javax.swing.AbstractAction;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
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
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.KeyStroke;
import javax.swing.RowFilter;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;

import org.jfree.chart.ChartMouseEvent;
import org.jfree.chart.ChartMouseListener;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.entity.XYItemEntity;

import icy.gui.component.PopupPanel;
import icy.gui.frame.IcyFrame;
import icy.gui.frame.IcyFrameAdapter;
import icy.gui.frame.IcyFrameEvent;
import plugins.fmp.multiSPOTS.MultiSPOTS;
import plugins.fmp.multiSPOTS.dlg.fractions.FractionSession.ChartPick;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.LazyExperiment;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent;
import plugins.fmp.multitools.experiment.spots.SpotConsumptionEventsCsv;
import plugins.fmp.multitools.service.SpotAcquisitionTimeline;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Group;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Input;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionData;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Illumination;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Key;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Reference;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceEstimation;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceKind;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceStatus;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Review;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Settings;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Tolerance;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionStore;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.measurement.SpotProcessingSettings.GapPolicy;
import plugins.fmp.multitools.experiment.spot.measurement.SpotProcessingSettings.TailPolicy;
import plugins.fmp.multitools.tools.chart.interaction.SpotChartRoiFocus;

/**
 * Fraction workspace. Preview and reference actions update one in-memory plan;
 * Load/save writes that plan to SpotFractionSettings.xml and spot-level consumption observations to SpotsDescription.csv. Primary measurements
 * and SpotsFractionMeasurements.csv are not written here.
 */
public final class _DlgCalculateFractions_ extends JPanel {
	private static final long serialVersionUID = 1L;
	private static final String FUTURE_CORRECTIONS = "Targeted corrections for an exceptional spot or image range are not in this workspace yet. "
			+ "Review issues here; change the initial reference or general occlusion rules in steps 1 and 2.";

	enum ReferenceSituation {
		INITIAL("Visible and intact at the start"), HIDDEN("Hidden at the start"),
		CONSUMED_LATER("Initially obscured; full consumption identified later"),
		NO_CONSUMPTION("No consumption observed — verified by user"),
		PRECONSUMED("Already partly consumed"), FAILED("Failed deposit"), OTHER("Choose another / external reference"),
		FULLY_CONSUMED("Fully consumed before first image (user tag)");
		private final String label;
		ReferenceSituation(String label) { this.label = label; }
		@Override public String toString() { return label; }
	}

	enum Step {
		OVERVIEW, REFERENCE, OCCLUSION, REVIEW
	}

	enum UnsavedChoice {
		SAVE, DISCARD, CANCEL
	}

	private MultiSPOTS parent;
	final JTabbedPane mainTabs = new JTabbedPane();
	final JComboBox<SpotMeasurementMethod> method = new JComboBox<>(SpotMeasurementMethod.values());
	final JComboBox<String> quantity = new JComboBox<>();
	final JComboBox<String> spotPicker = new JComboBox<>();
	final JComboBox<GapPolicy> similar = new JComboBox<>(GapPolicy.values());
	final JComboBox<GapPolicy> changing = new JComboBox<>(GapPolicy.values());
	final JComboBox<TailPolicy> tail = new JComboBox<>(TailPolicy.values());
	final JComboBox<Tolerance> toleranceMode = new JComboBox<>(Tolerance.values());
	final JComboBox<Illumination> illumination = new JComboBox<>(Illumination.values());
	final JComboBox<ReferenceEstimation> referenceEstimation = new JComboBox<>(ReferenceEstimation.values());
	final JSpinner baselineStart = new JSpinner(new SpinnerNumberModel(10.0, 0.0, 100000.0, 1.0));
	final JSpinner baselineEnd = new JSpinner(new SpinnerNumberModel(20.0, 0.0, 100000.0, 1.0));
	final JSpinner tolerance = new JSpinner(new SpinnerNumberModel(8.0, 0.0, 1000000.0, .5));
	final JSpinner maximumGap = new JSpinner(new SpinnerNumberModel(10.0, 0.0, 1000000.0, 1.0));
	final JSpinner median = new JSpinner(new SpinnerNumberModel(0, 0, 1000, 1));
	final JCheckBox spotOverride = new JCheckBox("Settings for selected spot only");
	final JCheckBox showAdvancedReference = new JCheckBox("Show advanced reference estimators");
	final JCheckBox showAdvancedOcclusion = new JCheckBox("Show advanced gap options");
	final JSpinner first = new JSpinner(new SpinnerNumberModel(1, 1, Integer.MAX_VALUE, 1));
	final JSpinner last = new JSpinner(new SpinnerNumberModel(1, 1, Integer.MAX_VALUE, 1));
	final JComboBox<SpotFractionChart.View> view = new JComboBox<>(SpotFractionChart.fractionViews());
	final JComboBox<SpotFractionChart.View> diagnosticView = new JComboBox<>(SpotFractionChart.diagnosticViews());
	final JComboBox<Group> aggregateGroup = new JComboBox<>();
	final JComboBox<SpotFractionAggregation.Measure> aggregateMeasure = new JComboBox<>(
			SpotFractionAggregation.Measure.values());
	final JCheckBox connectSimilar = new JCheckBox("Connect similar endpoints visually", true);
	final JTextField referenceValue = new JTextField(8);
	final JTextField referenceTime = new JTextField(8);
	final JTextField referenceSource = new JTextField(28);
	final JTable spots;
	final JTable reviews;
	final JTable issues;
	final JComboBox<String> spotFilter = new JComboBox<>(new String[] { "Required review", "Optional estimates", "All spots" });
	final JLabel reviewSummary = new JLabel("Preview calculation to find spots needing review.");
	private final JTextArea reviewTask = note(2);
	private final List<JButton> actionButtons = new ArrayList<>();
	final JTable gaps = new JTable(tableModel("Samples (1-based)", "Time (min)", "Bracket (min)",
			"Before", "After", "Situation", "Result"));
	final JComboBox<ReferenceSituation> referenceSituation = new JComboBox<>(ReferenceSituation.values());
	final JCheckBox rawMeasurements = new JCheckBox("Original measurements");
	final JCheckBox editReferenceFields = new JCheckBox("Edit reference value, time or justification");
	private final JPanel referenceFields = column();
	private final JPanel consumptionFields = column();
	final JSpinner consumptionImage = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
	final JSpinner consumptionLastImage = new JSpinner(new SpinnerNumberModel(0, 0, Integer.MAX_VALUE, 1));
	final JCheckBox consumptionWholeRecording = new JCheckBox("Whole recording", true);
	private final JLabel consumptionFirstLabel = new JLabel();
	private final JPanel consumptionRangeRow = row(new JLabel("Last camera image (inclusive)"), consumptionLastImage);
	private final JTextArea consumptionExplanation = note(2);
	final JCheckBox acceptEarlierUnknown = new JCheckBox("Accept unavailable earlier fractions as unknown");
	final JCheckBox assignEarlierZero = new JCheckBox("Assign consumed = 0 before this image (step to 1 at this image)");
	final JTextField consumptionComment = new JTextField(35);
	private final JLabel consumptionTime = new JLabel("Choose the first fully consumed camera image.");
	private final JButton currentImageButton = button("Use current image", this::useCurrentConsumptionImage);
	private final JButton validateConsumptionButton = button("Validate consumption observation", this::validateConsumption);
	private final JButton removeConsumptionButton = button("Remove consumption observation", this::removeConsumption);
	private final JButton resetConsumptionButton = button("Reset observation fields", this::resetConsumption);
	private final Map<String, SpotConsumptionEvent> pendingEvents = new LinkedHashMap<>();
	private final Map<String, ConsumptionDraft> consumptionDrafts = new LinkedHashMap<>();
	private boolean loadingConsumption;
	private final JTextArea referenceAdvice = note(2);
	private final JTextArea referenceProposal = note(2);
	private final JTextArea gapStatus = note(1);
	private final JTabbedPane chartsTabs = new JTabbedPane();
	private Step chartReturnStep = Step.REFERENCE;
	private final JButton inspectReferenceButton = button("Choose an observation on chart", this::inspectReference);
	private final JButton showGapButton = button("Show selected gap in Charts", this::showSelectedGap);
	private final JButton returnToStepButton = button("Return to calculation step", () -> {
		mainTabs.setSelectedIndex(0); showStep(chartReturnStep);
	});

	private final JLabel unsaved = new JLabel("No unsaved changes");
	private final JTextArea inputStatus = note(2);
	private final JTextArea spotStatus = note(2);
	private final JTextArea status = note(2);
	private final JTextArea referenceStatus = note(2);
	private final JTextArea context = note(2);
	private final JTextArea report = new JTextArea(6, 40);
	private final DefaultTableModel spotModel = tableModel("Spot", "Cage", "Reference status", "Reason / source", "Next step", "hmax", "Reviewed by user");
	private final TableRowSorter<DefaultTableModel> spotSorter = new TableRowSorter<>(spotModel);
	private final DefaultTableModel reviewModel = tableModel("Experiment", "Spot", "Method", "Quantity", "Reason");
	private final DefaultTableModel issueModel = tableModel("Spot", "Issue");
	private final ChartPanel individualChart = new ChartPanel(null);
	private final ChartPanel aggregateChart = new ChartPanel(null);
	private final ChartPanel diagnosticsChart = new ChartPanel(null);
	private final CardLayout stepLayout = new CardLayout();
	private final JPanel stepPanel = new JPanel(stepLayout);
	private final JPanel advancedReference = new JPanel();
	private final JPanel advancedOcclusion = new JPanel();
	private final JButton previewButton = button("Preview calculation", this::preview);
	private final JButton reviewSpotButton = button("Review selected spot", this::reviewSelectedSpot);
	private final JButton nextSpotButton = button("Next review item", this::nextUnresolvedSpot);
	private final JButton markReviewedButton = button("Mark reviewed", this::markReviewed);
	final JComboBox<String> resetReferenceScope = new JComboBox<>(new String[] { "Selected spot", "All spots in this experiment" });
	private final JButton resetReferenceButton = button("Reset reference decisions", this::resetReferenceDecisions);
	private final JButton reviewIssueButton = button("Review selected issue", this::reviewSelectedIssue);
	private final JButton backButton = button("Back to the three steps", () -> showStep(Step.OVERVIEW));
	private final JButton approveButton = button("Approve reference", this::approveReference);
	private final JButton borrowButton = button("Borrow initial reference", () -> borrow(false));
	private final JButton preconsumedButton = button("Estimate from comparable spots", () -> borrow(false));
	private final JButton excludeButton = button("Exclude failed deposit", this::excludeDeposit);
	private final JButton removeOverrideButton = button("Remove spot override", this::removeOverride);
	private final JButton restoreButton = button("Restore saved fraction settings and references", this::restoreSaved);
	private final JButton saveButton = button("Save fraction settings and references", this::save);
	private final JButton batchButton = button("Apply & save range", this::batch);
	private final JButton reviewListButton = button("Saved review list", this::loadReviewList);
	private final JButton openReviewButton = button("Open selected review item", this::openReview);
	private final JButton locateButton = button("Locate spot", this::locateSpot);
	private final JButton openReferenceButton = button("Open Find hmax - initial reference", this::openReferenceFromChart);
	private final JButton stop = new JButton("Stop after current experiment");

	private State current;
	private SpotFractionPlan savedPlan;
	private Settings formBaseline = Settings.DEFAULT;
	private final Map<Key, Settings> pendingSettings = new LinkedHashMap<>();
	private final Map<String, Draft> referenceDrafts = new LinkedHashMap<>();
	private List<SavedReview> savedReviews = new ArrayList<>();
	private Key controlsKey;
	private String referenceSpot;
	private Step step = Step.OVERVIEW;
	private boolean busy;
	private boolean updating;
	private boolean refreshing;
	/** Preview restores the selected row without opening the acquisition chart. */
	private boolean suppressSpotPresentation;
	/** True after this selection already opened the acquisition chart, so the same click does not open it twice. */
	private boolean spotChartFollowsSelection;
	private volatile boolean cancelRequested;
	private boolean suppressClose;
	private String reviewSpotToSelect;
	private ChartPick pendingChartPick;
	private IcyFrame workspace;
	private FractionChartsPanel fractionCharts;
	private int acceptedExperimentIndex = -1;
	private SpotMeasurementMethod acceptedMethod;
	private String acceptedQuantity;
	boolean synchronousForTest;
	UnsavedChoice unsavedChoiceForTest;
	private Target testTarget;
	private String testBin = "";
	private List<Input> testInputs;
	private SpotMeasurementMethod testInputMethod;
	private String testInputQuantity;

	public _DlgCalculateFractions_() {
		super(new BorderLayout(4, 4));
		spots = new JTable(spotModel) {
			private static final long serialVersionUID = 1L;
			@Override public String getToolTipText(MouseEvent e) {
				int row = rowAtPoint(e.getPoint()), col = columnAtPoint(e.getPoint());
				return row >= 0 && col >= 0 ? String.valueOf(getValueAt(row, col)) : null;
			}
		};
		reviews = new JTable(reviewModel);
		issues = new JTable(issueModel);
		for (JComboBox<?> combo : Arrays.asList(method, quantity, spotPicker, similar, changing, tail, toleranceMode,
				illumination, referenceEstimation, view, diagnosticView, aggregateMeasure, aggregateGroup))
			combo.setRenderer(renderer());
		method.setRenderer(availabilityRenderer(value -> !(value instanceof SpotMeasurementMethod)
				|| methodAvailable((SpotMeasurementMethod) value)));
		quantity.setRenderer(availabilityRenderer(value -> !(value instanceof String) || quantityAvailable((String) value)));
		add(buildHeader(), BorderLayout.NORTH);
		mainTabs.addTab("Calculate fractions", buildCalculateTab());
		mainTabs.addTab("Charts", buildChartsTab());
		mainTabs.addTab("Load/save", buildLoadSaveTab());
		add(mainTabs, BorderLayout.CENTER);
		add(status, BorderLayout.SOUTH);
		setMinimumSize(new Dimension(760, 520));
		readControls(Settings.DEFAULT);
		setQuantities();
		formBaseline = Settings.DEFAULT;
		controlsKey = selection();
		wireListeners();
		filterSpotRows();
		updateReferenceGuidance();
		view.setSelectedItem(SpotFractionChart.View.FRACTION_CONSUMED);
		showStep(Step.OVERVIEW);
		refreshInputStatus();
		refreshActionStates();
	}

	private PopupPanel sectionPopup;

	public void init(JPanel mainPanel, String title, MultiSPOTS parent0) {
		this.parent = parent0;
		sectionPopup = new PopupPanel(title);
		sectionPopup.getMainPanel().setLayout(new BorderLayout());
		sectionPopup.getMainPanel().add(buildSectionTabs(), BorderLayout.CENTER);
		sectionPopup.collapse();
		mainPanel.add(sectionPopup);
		for (Component child : sectionPopup.getComponents()) {
			if (child instanceof ItemSelectable)
				((ItemSelectable) child).addItemListener(e -> {
					if (e.getStateChange() == ItemEvent.SELECTED)
						SwingUtilities.invokeLater(this::showSelectedMeasureOnCharts);
				});
		}
		parent.expListComboLazy.addItemListener(e -> {
			if (updating || busy || e.getStateChange() != ItemEvent.SELECTED)
				return;
			int now = parent.expListComboLazy.getSelectedIndex();
			if (now == acceptedExperimentIndex)
				return;
			int previous = acceptedExperimentIndex;
			Key key = current != null ? current.selection : new Key(acceptedMethod, acceptedQuantity, "");
			Target oldTarget = current != null ? current.target : safeTarget(previous, acceptedMethod);
			if (!saveBeforeExperimentChange(key, oldTarget)) {
				updating = true;
				if (previous >= 0)
					parent.expListComboLazy.setSelectedIndex(previous);
				updating = false;
				return;
			}
			acceptedExperimentIndex = now;
			clearForNewSelection(true);
			int shown = Math.max(1, now + 1);
			first.setValue(shown);
			last.setValue(shown);
			status.setText("Experiment changed. Restore saved settings or preview to calculate.");
			if (sectionPopup.isExpanded())
				showSelectedMeasureOnCharts();
		});
		acceptedExperimentIndex = parent.expListComboLazy.getSelectedIndex();
		setQuantities();
		int shown = Math.max(1, acceptedExperimentIndex + 1);
		first.setValue(shown);
		last.setValue(shown);
		refreshInputStatus();
	}

	JTabbedPane buildSectionTabs() {
		JTabbedPane tabs = new JTabbedPane();
		JButton open = new JButton("Open calculation workspace");
		open.addActionListener(event -> { mainTabs.setSelectedIndex(0); openWorkspace(); });
		tabs.addTab("Calculate fractions", column(note("Saved measurements, then references, gaps and fractions"), row(open)));
		fractionCharts = new FractionChartsPanel(this);
		tabs.addTab("Charts", fractionCharts);
		JButton loadSave = new JButton("Open fraction Load/save");
		loadSave.addActionListener(event -> { mainTabs.setSelectedIndex(2); openWorkspace(); });
		tabs.addTab("Load/save", column(note("Restore or save fraction settings, references and consumption observations."), row(loadSave)));
		return tabs;
	}

	void prepareFractionCharts(boolean refresh, Runnable display) {
		if (busy) return;
		if (!refresh && current != null && current.selection.equals(selection())) { display.run(); return; }
		run(new Task() {
			@Override State execute() throws Exception { previewNow(); return current; }
			@Override void complete(State state) { display.run(); }
		}, false);
	}

	org.jfree.chart.JFreeChart fractionChart(boolean aggregated) {
		return fractionChart(aggregated, true);
	}
	org.jfree.chart.JFreeChart fractionChart(boolean aggregated, boolean showFly) {
		Row row = selectedRow();
		return aggregated ? aggregateChart.getChart() : row == null ? null
				: SpotFractionChart.create(row, (SpotFractionChart.View) view.getSelectedItem(), connectSimilar.isSelected(), showFly);
	}
	List<Row> fractionRows() { return current == null ? Collections.emptyList() : current.rows; }
	List<Group> fractionGroups() { return current == null ? Collections.emptyList() : current.groups; }
	Experiment fractionExperiment() { return current == null ? null : current.target.experiment; }


	private void openWorkspace() {
		if (workspace == null || !workspace.isVisible()) {
			workspace = new IcyFrame("Calculate spot fractions", true, true, true, true);
			workspace.setLayout(new BorderLayout());
			workspace.add(this, BorderLayout.CENTER);
			workspace.setSize(1100, 850);
			workspace.setMinimumSizeInternal(new Dimension(780, 560));
			workspace.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
			workspace.addFrameListener(new IcyFrameAdapter() {
				@Override
				public void icyFrameClosing(IcyFrameEvent event) {
					if (suppressClose)
						return;
					if (!attemptClose())
						return;
					suppressClose = true;
					workspace.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
					workspace.close();
				}
			});
			workspace.addToDesktopPane();
			workspace.center();
		}
		suppressClose = false;
		workspace.setVisible(true);
		workspace.requestFocus();
	}

	/** @return false when the workspace must stay open */
	boolean attemptClose() {
		if (suppressClose)
			return true;
		Key key = current != null ? current.selection : selection();
		if (!resolveUnsaved("Close the calculation workspace", key, saveTarget(), false))
			return false;
		return true;
	}

	private JPanel buildHeader() {
		JPanel header = column();
		header.add(row(new JLabel("Measurements"), method, new JLabel("Quantity"), quantity, new JLabel("Spot"),
				spotPicker, unsaved));
		header.add(inputStatus);
		header.add(spotStatus);
		inputStatus.setText(
				"No experiment selected. This workspace reads existing primary files and does not acquire images or rewrite them.");
		spotPicker.setToolTipText("The selected spot stays in effect on every tab and calculation step.");
		return header;
	}

	private JPanel buildCalculateTab() {
		JPanel tab = new JPanel(new BorderLayout(3, 3));
		tab.add(row(previewButton, backButton), BorderLayout.NORTH);
		stepPanel.add(buildOverview(), Step.OVERVIEW.name());
		stepPanel.add(scroll(buildReference()), Step.REFERENCE.name());
		stepPanel.add(scroll(buildOcclusion()), Step.OCCLUSION.name());
		stepPanel.add(buildReview(), Step.REVIEW.name());
		spots.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		spots.setRowSorter(spotSorter);
		JScrollPane spotScroll = new JScrollPane(spots);
		spotScroll.setColumnHeaderView(spots.getTableHeader());
		spotScroll.setPreferredSize(new Dimension(760, 140));
		JPanel queue = new JPanel(new BorderLayout(3, 3));
		queue.setBorder(BorderFactory.createTitledBorder("Local review — current experiment / method / quantity"));
		queue.add(column(reviewSummary, row(new JLabel("Show"), spotFilter, reviewSpotButton, nextSpotButton)), BorderLayout.NORTH);
		queue.add(spotScroll, BorderLayout.CENTER);
		queue.add(new JLabel("Select a spot needing review and Review, double-click its row, or press Enter."), BorderLayout.SOUTH);
		int[] widths = { 90, 40, 150, 295, 140, 65, 100 };
		for (int i = 0; i < widths.length; i++) spots.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		JPanel center = new JPanel(new BorderLayout());
		center.add(column(context, reviewTask), BorderLayout.NORTH);
		reviewTask.setVisible(false);
		reviewTask.setRows(3);
		center.add(stepPanel, BorderLayout.CENTER);
		center.setMinimumSize(new Dimension(0, 150));
		spotScroll.setMinimumSize(new Dimension(0, 70));
		queue.setMinimumSize(new Dimension(0, 145));
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, queue, center) {
			private static final long serialVersionUID = 1L;
			private boolean placed;
			@Override public void doLayout() {
				if (!placed && getHeight() > 0) { setDividerLocation((int) (getHeight() * .35)); placed = true; }
				super.doLayout();
			}
		};
		split.setResizeWeight(.35);
		tab.add(split, BorderLayout.CENTER);
		return tab;
	}

	private JPanel buildOverview() {
		JPanel panel = column();
		panel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
		panel.add(note(
				"Establish the initial reference, then the general gap rules. Preview updates the working calculation without writing a file. "
						+ "Return here with Back to the three steps. Saving is on the Load/save tab."));
		panel.add(Box.createVerticalStrut(8));
		panel.add(stepButton("1. Find hmax - initial reference",
				"hmax is the original unconsumed deposit for this spot, method and quantity. It is not the largest measurement in the recording.",
				Step.REFERENCE));
		panel.add(stepButton("2. Handle occlusions",
				"General rules for gaps: similar endpoints, changed endpoints, tolerance, duration and the final gap.",
				Step.OCCLUSION));
		panel.add(stepButton("3. Review fractions",
				"Check unresolved references and gaps, then return to the relevant step.",
				Step.REVIEW));
		panel.add(Box.createVerticalStrut(8));
		return panel;
	}

	private JPanel stepButton(String title, String explanation, Step destination) {
		JPanel panel = column();
		JButton open = button(title, () -> showStep(destination));
		open.setAlignmentX(Component.LEFT_ALIGNMENT);
		panel.add(open);
		panel.add(note(explanation));
		panel.add(Box.createVerticalStrut(6));
		return panel;
	}

	private JPanel buildReference() {
		JPanel panel = column();
		panel.add(note("Choose the situation for this spot. hmax is its original, unconsumed deposit, not the recording maximum."));
		panel.add(row(new JLabel("Situation"), referenceSituation));
		consumptionFields.add(consumptionExplanation);
		consumptionFields.add(consumptionWholeRecording);
		consumptionFields.add(row(consumptionFirstLabel, consumptionImage, currentImageButton));
		consumptionFields.add(consumptionRangeRow);
		consumptionFields.add(consumptionTime);
		consumptionFields.add(acceptEarlierUnknown);
		consumptionFields.add(assignEarlierZero);
		consumptionFields.add(row(new JLabel("Comment"), consumptionComment));
		consumptionFields.add(row(validateConsumptionButton, removeConsumptionButton, resetConsumptionButton));
		consumptionFields.add(note("Validate previews this observation for every method. Save on Load/save stores it in SpotsDescription.csv. Filtered-image references can use the median of a verified intact scope."));
		consumptionFields.setVisible(false);
		panel.add(consumptionFields);
		consumptionImage.setToolTipText("Original camera viewer T index, starting at zero. This is not a measurement sample or kymograph bin index.");
		acceptEarlierUnknown.setToolTipText("Close reference review for the unavailable beginning. Those fractions remain missing and aggregate coverage remains incomplete there.");
		assignEarlierZero.setToolTipText("Explicit user assignment for every method: consumed = 0 before the selected image, then 1. Resolves reference and gap review without defining hmax.");
		panel.add(referenceStatus);
		panel.add(section("Proposed reference", referenceProposal, referenceAdvice));
		panel.add(row(approveButton, inspectReferenceButton, borrowButton, preconsumedButton, excludeButton));
		panel.add(row(markReviewedButton));
		panel.add(row(new JLabel("Reset scope"), resetReferenceScope, resetReferenceButton));
		panel.add(note("Reset applies to the current measurement method and quantity."));
		resetReferenceScope.setToolTipText("Reset references and user-reviewed flags for the current measurement method and quantity, then recalculate. Consumption observations have separate removal controls.");
		referenceFields.add(column(row(new JLabel("Reference value"), referenceValue, new JLabel("Time (seconds)"), referenceTime),
				row(new JLabel("Source / justification"), referenceSource)));
		panel.add(editReferenceFields);
		panel.add(referenceFields);
		referenceFields.setVisible(false);
		panel.add(note("Approve validates the decision in memory. Save on Load/save writes it to disk."));
		approveButton.setToolTipText(
				"Validate this reference into the working calculation. Approving a delayed observation does not recover consumption before that time. Saving to disk is separate.");
		borrowButton.setToolTipText(
				"Use the median of approved initial references from the same cage. Donor names are stored. Failed deposits are not donors.");
		preconsumedButton.setToolTipText(
				"The first clear view is already partly consumed. Estimate hmax from comparable approved donors in the same cage, stimulus and concentration.");
		excludeButton.setToolTipText(
				"Mark a failed deposit. The spot is omitted from aggregates and is not converted into apparent consumption.");
		removeOverrideButton.setToolTipText(
				"Delete the selected spot's settings override. It then inherits the experiment settings.");
		showAdvancedReference.setToolTipText(
				"Choose a whole-recording median only after verifying no feeding, or a verified pre-feeding period for a spot consumed later.");
		advancedReference.setLayout(new BoxLayout(advancedReference, BoxLayout.Y_AXIS));
		advancedReference.add(note(
				"Image-filter signals automatically propose intact or consumed-later spots using comparable spots in the same cage. Automatic references remain editable; ambiguous signals require review. An empty-looking beginning can also be a failed deposit."));
		advancedReference.add(note(
				"Maximum valid observation is the largest valid sample, not hmax. Earlier consumption is ignored, and a later peak can overstate the original deposit."));
		advancedReference.add(note(
				"For an intact spot, choose Median of whole recording after verifying no feeding. For a spot consumed later, choose Median of verified pre-feeding period and set its bounds. Both require at least three valid observations and a positive median."));
		advancedReference.add(row(new JLabel("Estimate reference"), referenceEstimation));
		advancedReference.add(row(new JLabel("Baseline period (minutes)"), baselineStart, new JLabel("to"), baselineEnd));
		referenceEstimation.setToolTipText(
				"Medians use valid raw observations before gap filling or smoothing. Filtered-image Initial valid observation also uses the median of a saved verified no-consumption interval. Explicit and borrowed references remain in effect.");
		baselineStart.setToolTipText(
				"Choose a verified period with no feeding. At least three unflagged observations and a positive median are required per spot.");
		baselineEnd.setToolTipText(baselineStart.getToolTipText());
		panel.add(showAdvancedReference);
		panel.add(advancedReference);
		advancedReference.setVisible(false);
		return panel;
	}

	private JPanel buildOcclusion() {
		JPanel panel = column();
		panel.add(note("Set the general rules, then Preview calculation to see which gaps are filled. Filled values are estimates."));
		panel.add(section("Apply settings to", row(spotOverride, removeOverrideButton)));
		panel.add(row(new JLabel("Similar endpoints"), similar, new JLabel("Changed endpoints"), changing));
		panel.add(row(new JLabel("Tolerance"), toleranceMode, tolerance, new JLabel("Maximum gap (minutes)"), maximumGap));
		panel.add(row(new JLabel("Final gap"), tail));
		panel.add(disclosure("How these rules work",
				"Similar endpoints agree within tolerance. Changed endpoints do not. Only fly-only internal gaps with usable brackets and a short enough bracket duration can be filled. "
				+ "Initial gaps stay missing. Missing images and failed detections are not fly visits. Final gaps use their separate policy."));
		gaps.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		gaps.setAutoCreateRowSorter(true);
		JScrollPane gapScroll = new JScrollPane(gaps);
		gapScroll.setColumnHeaderView(gaps.getTableHeader());
		gapScroll.setPreferredSize(new Dimension(700, 130));
		int[] widths = { 100, 130, 100, 75, 75, 210, 150 };
		for (int i = 0; i < widths.length; i++) gaps.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		panel.add(section("Gaps in the selected spot (last preview)", gapStatus, gapScroll, row(showGapButton)));
		similar.setToolTipText(
				"Policy used only when the bracketing values agree within tolerance. Linear interpolation is an estimate.");
		changing.setToolTipText(
				"Policy used when the bracketing values disagree. The interval remains marked as a change.");
		tail.setToolTipText(
				"A final gap can stay missing, hold the last valid value as an explicit estimate, or request review. It is not an ordinary internal occlusion.");
		maximumGap.setToolTipText("Longer brackets stay missing, including when the endpoints would otherwise qualify.");
		toleranceMode.setToolTipText(
				"Percentage is relative to the fixed initial reference. Robust noise uses three sigma from the MAD of adjacent valid differences and needs at least five pairs.");
		spotOverride.setToolTipText(
				"Store these gap settings on the selected spot. Other spots keep the experiment settings. References are never copied by a range update.");
		showAdvancedOcclusion.setToolTipText(
				"Smoothing and common multiplicative drift are optional. Both stay out of the reference itself.");
		advancedOcclusion.setLayout(new BoxLayout(advancedOcclusion, BoxLayout.Y_AXIS));
		advancedOcclusion.add(note(
				"Median smoothing runs inside finite stretches of real samples. It does not create a reference and does not fill gaps. Zero turns it off."));
		advancedOcclusion.add(note(
				"Common multiplicative drift is off by default. It estimates a shared factor and does not model additive or nonlinear illumination. Inspect the diagnostic chart before using it as a biological correction."));
		advancedOcclusion.add(row(new JLabel("Median radius (samples; 0 = off)"), median));
		advancedOcclusion.add(row(new JLabel("Common multiplicative drift"), illumination));
		illumination.setToolTipText(
				"Optional estimate: at most two changing spots per cage, and a strict majority of valid aligned spots (at least five in one cage). Insufficient support leaves the factor unknown.");
		median.setToolTipText(advancedOcclusion.getComponent(0) instanceof JTextArea
				? ((JTextArea) advancedOcclusion.getComponent(0)).getText()
				: "Median radius in samples. Zero disables smoothing.");
		panel.add(showAdvancedOcclusion);
		panel.add(advancedOcclusion);
		advancedOcclusion.setVisible(false);
		return panel;
	}

	private JPanel buildReview() {
		JPanel panel = new JPanel(new BorderLayout(3, 3));
		JPanel north = column();
		north.add(note(
				"This step shows the working calculation: ready spots, excluded deposits, and issues still open. It does not edit individual samples."));
		north.add(note(FUTURE_CORRECTIONS));
		north.add(row(reviewIssueButton));
		panel.add(north, BorderLayout.NORTH);
		issues.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		panel.add(new JScrollPane(issues), BorderLayout.CENTER);
		return panel;
	}

	private JPanel buildChartsTab() {
		JTabbedPane charts = chartsTabs;
		JPanel individual = new JPanel(new BorderLayout(3, 3));
		individual.add(column(row(new JLabel("Display"), view, rawMeasurements, connectSimilar),
				row(locateButton, openReferenceButton, returnToStepButton), note(
				"Fractions require a usable initial reference. Select Original measurements to compare with measurement charts. Click a valid observation to propose its original value as hmax. Dashed fraction segments are estimates or visual connections.")),
				BorderLayout.NORTH);
		individualChart.setPreferredSize(new Dimension(760, 360));
		individual.add(individualChart, BorderLayout.CENTER);
		charts.addTab("Individual fractions", individual);
		JPanel aggregates = new JPanel(new BorderLayout(3, 3));
		aggregates.add(row(new JLabel("Group"), aggregateGroup, new JLabel("Fraction aggregate"), aggregateMeasure),
				BorderLayout.NORTH);
		aggregates.add(aggregateChart, BorderLayout.CENTER);
		aggregates.add(note(
				"Membership is fixed by cage, stimulus and concentration. Totals and means stay missing until every non-excluded spot contributes. The lower plot is available versus expected spots. Visual connections are not contributions."),
				BorderLayout.SOUTH);
		charts.addTab("Aggregated fractions", aggregates);
		JPanel diagnostics = new JPanel(new BorderLayout(3, 3));
		diagnostics.add(row(new JLabel("Selected spot"), diagnosticView), BorderLayout.NORTH);
		diagnostics.add(diagnosticsChart, BorderLayout.CENTER);
		diagnostics.add(note(
				"Drift factor and the number of spots that supported it. This is a diagnostic for the optional common-drift estimate, not a fraction."),
				BorderLayout.SOUTH);
		charts.addTab("Correction diagnostics", diagnostics);
		connectSimilar.setToolTipText(
				"Draws a dashed line across similar-endpoint gaps that were left missing. It does not replace those NaNs.");
		locateButton.setToolTipText("Show this spot in the camera viewer when that viewer is open.");
		openReferenceButton.setToolTipText(
				"Go to Find hmax. A chart click fills the reference from the original measurement, not from the plotted fraction.");
		JPanel wrap = new JPanel(new BorderLayout());
		wrap.add(charts, BorderLayout.CENTER);
		return wrap;
	}

	private JComponent buildLoadSaveTab() {
		JPanel panel = column();
		panel.add(section("This experiment", note(
				"Restore and Save move SpotFractionSettings.xml: processing settings, reference decisions and the saved review list. "
						+ "Consumption observations are saved once in results/SpotsDescription.csv and shared by all methods. Primary measurement files are unchanged. SpotsFractionMeasurements.csv is not written here."),
				row(restoreButton, saveButton)));
		restoreButton.setToolTipText(
				"Replace the working settings and references with the file on disk. Unsaved work is saved, discarded, or left as it is.");
		saveButton.setToolTipText(
				"Write the working settings and references to SpotFractionSettings.xml. A failed save keeps the edits and leaves this workspace open.");
		panel.add(section("Experiment range", note(
				"The inclusive 1-based range receives the experiment-level settings now in effect. Approved references are not copied between experiments. "
						+ "Spot overrides already in each file are kept. Stop finishes the experiment in progress and leaves the rest for a later range."),
				row(new JLabel("Experiments"), first, new JLabel("to"), last, batchButton, stop)));
		stop.setToolTipText("Finish the experiment in progress, keep what was saved, and do not start the next one.");
		panel.add(section("Saved review list", note(
				"These are the pending items stored in the last saved calculation files for the range, including the active vertical bin. "
						+ "Opening an item loads that experiment, method, quantity and spot. It does not load images."),
				new JScrollPane(reviews), row(reviewListButton, openReviewButton)));
		reviews.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		JScrollPane reportScroll = new JScrollPane(report);
		report.setEditable(false);
		report.setLineWrap(true);
		report.setWrapStyleWord(true);
		panel.add(section("Batch report", note("Per-experiment results from the latest range update or review-list read."),
				reportScroll));
		return scroll(panel);
	}

	private void wireListeners() {
		spotFilter.addActionListener(e -> {
			if (!updating) applySpotFilter();
		});
		spots.addMouseListener(new MouseAdapter() {
			@Override public void mouseClicked(MouseEvent e) {
				if (e.getButton() != MouseEvent.BUTTON1 || spots.rowAtPoint(e.getPoint()) < 0)
					return;
				if (e.getClickCount() == 2)
					reviewSelectedSpot();
				else if (spotFilter.getSelectedIndex() == 0 && !spotChartFollowsSelection)
					presentSelectedSpot();
			}
		});
		spots.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ENTER"), "reviewSpot");
		spots.getActionMap().put("reviewSpot", new AbstractAction() {
			private static final long serialVersionUID = 1L;
			@Override public void actionPerformed(java.awt.event.ActionEvent e) { reviewSelectedSpot(); }
		});
		referenceSituation.addActionListener(e -> {
			if (referenceSituation.getSelectedItem() == ReferenceSituation.OTHER) {
				editReferenceFields.setSelected(true); referenceFields.setVisible(true);
			}
			updateReferenceGuidance();
			updateConsumptionTime();
		});
		consumptionImage.addChangeListener(e -> { if (!loadingConsumption) { updateConsumptionTime(); refreshActionStates(); } });
		consumptionLastImage.addChangeListener(e -> { if (!loadingConsumption) { updateConsumptionTime(); refreshActionStates(); } });
		consumptionWholeRecording.addActionListener(e -> { updateReferenceGuidance(); updateConsumptionTime(); refreshActionStates(); });
		acceptEarlierUnknown.addActionListener(e -> { if (acceptEarlierUnknown.isSelected()) assignEarlierZero.setSelected(false); refreshActionStates(); });
		assignEarlierZero.addActionListener(e -> { if (assignEarlierZero.isSelected()) acceptEarlierUnknown.setSelected(false); updateConsumptionTime(); refreshActionStates(); });
		consumptionComment.getDocument().addDocumentListener(new DocumentListener() {
			public void insertUpdate(DocumentEvent e) { changedUpdate(e); }
			public void removeUpdate(DocumentEvent e) { changedUpdate(e); }
			public void changedUpdate(DocumentEvent e) { if (!loadingConsumption) refreshActionStates(); }
		});
		editReferenceFields.addActionListener(e -> {
			referenceFields.setVisible(editReferenceFields.isSelected()); revalidate();
		});
		resetReferenceScope.addActionListener(e -> refreshActionStates());
		rawMeasurements.addActionListener(e -> { updateChart(); refreshActionStates(); });
		gaps.getSelectionModel().addListSelectionListener(e -> refreshActionStates());
		method.addActionListener(e -> {
			if (updating)
				return;
			SpotMeasurementMethod chosen = (SpotMeasurementMethod) method.getSelectedItem();
			if (chosen == null || chosen == acceptedMethod)
				return;
			Key key = new Key(acceptedMethod, acceptedQuantity, "");
			Target oldTarget = current != null ? current.target : safeTarget(acceptedExperimentIndex, acceptedMethod);
			if (!resolveUnsaved("Change measurement method", key, oldTarget, false)) {
				updating = true;
				method.setSelectedItem(acceptedMethod);
				updating = false;
				return;
			}
			acceptedMethod = chosen;
			clearForNewSelection(true);
			status.setText("Method changed. Restore saved settings or preview to calculate.");
			showSelectedMeasureOnCharts();
		});
		quantity.addActionListener(e -> {
			if (updating)
				return;
			String chosen = (String) quantity.getSelectedItem();
			if (chosen == null || chosen.equals(acceptedQuantity))
				return;
			Key key = new Key(acceptedMethod, acceptedQuantity, "");
			Target oldTarget = current != null ? current.target : saveTarget();
			if (!resolveUnsaved("Change measured quantity", key, oldTarget, false)) {
				updating = true;
				quantity.setSelectedItem(acceptedQuantity);
				updating = false;
				return;
			}
			acceptedQuantity = chosen;
			clearForNewSelection(false);
			status.setText("Quantity changed. References and settings for this quantity are separate.");
			showSelectedMeasureOnCharts();
		});
		spotPicker.addActionListener(e -> {
			if (!updating)
				selectSpotByName((String) spotPicker.getSelectedItem());
		});
		spots.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !updating)
				selectionChanged();
		});
		issues.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !updating)
				refreshActionStates();
		});
		reviews.getSelectionModel().addListSelectionListener(e -> {
			if (!e.getValueIsAdjusting() && !updating)
				refreshActionStates();
		});
		spotOverride.addActionListener(e -> {
			if (!updating)
				retargetSettings(activeSettingsKey());
		});
		for (JComboBox<?> combo : Arrays.asList(similar, changing, tail, illumination))
			combo.addActionListener(e -> {
				if (!updating)
					refreshActionStates();
			});
		toleranceMode.addActionListener(e -> {
			syncTolerance();
			if (!updating)
				refreshActionStates();
		});
		referenceEstimation.addActionListener(e -> {
			syncBaselineControls();
			if (!updating)
				refreshActionStates();
		});
		for (JSpinner spinner : Arrays.asList(tolerance, maximumGap, median, baselineStart, baselineEnd))
			spinner.addChangeListener(e -> {
				if (!updating)
					refreshActionStates();
			});
		DocumentListener documents = new DocumentListener() {
			@Override
			public void insertUpdate(DocumentEvent e) {
				documentEdited();
			}

			@Override
			public void removeUpdate(DocumentEvent e) {
				documentEdited();
			}

			@Override
			public void changedUpdate(DocumentEvent e) {
				documentEdited();
			}
		};
		referenceValue.getDocument().addDocumentListener(documents);
		referenceTime.getDocument().addDocumentListener(documents);
		referenceSource.getDocument().addDocumentListener(documents);
		showAdvancedReference.addActionListener(e -> {
			advancedReference.setVisible(showAdvancedReference.isSelected());
			revalidate();
		});
		showAdvancedOcclusion.addActionListener(e -> {
			advancedOcclusion.setVisible(showAdvancedOcclusion.isSelected());
			revalidate();
		});
		view.addActionListener(e -> updateChart());
		connectSimilar.addActionListener(e -> updateChart());
		diagnosticView.addActionListener(e -> updateChart());
		aggregateGroup.addActionListener(e -> {
			if (!updating)
				updateAggregateChart();
		});
		aggregateMeasure.addActionListener(e -> updateAggregateChart());
		// Tab navigation must preserve chart zoom and interval highlighting.
		stop.addActionListener(e -> {
			cancelRequested = true;
			stop.setEnabled(false);
		});
		individualChart.addChartMouseListener(new ChartMouseListener() {
			@Override
			public void chartMouseMoved(ChartMouseEvent event) {
			}

			@Override
			public void chartMouseClicked(ChartMouseEvent event) {
				Row row = selectedRow();
				if (row == null || busy || !(event.getEntity() instanceof XYItemEntity))
					return;
				if (row.fullyConsumed) {
					status.setText("This spot is declared fully consumed. No hmax is needed; clear the tag in Define spots if the declaration is incorrect.");
					return;
				}
				if (!rawMeasurements.isSelected() && row.input.consumptionEvent != null
						&& row.input.consumptionEvent.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP) {
					status.setText("This curve is a user-assigned consumption step. Select Original measurements to choose an observed reference.");
					return;
				}
				int sample = ((XYItemEntity) event.getEntity()).getItem();
				if (!fillReferenceFromSample(row, sample))
					status.setText(
							"Choose a valid positive observation. Occluded, missing and non-positive samples cannot set hmax, and the plotted fraction is not used.");
			}
		});
		syncTolerance();
		syncBaselineControls();
	}

	private void documentEdited() {
		if (!updating) {
			updateReferenceGuidance();
			refreshActionStates();
		}
	}

	void showStep(Step next) {
		step = next;
		stepLayout.show(stepPanel, next.name());
		backButton.setVisible(next != Step.OVERVIEW);
		refreshActionStates();
	}

	Step testingStep() {
		return step;
	}

	boolean testingUnsaved() {
		return isUnsaved();
	}

	Row testingRow(String name) {
		return rowByName(name);
	}

	SpotFractionPlan testingPlan() {
		return current == null ? null : current.plan;
	}

	void useTestingTarget(Path results, String bin, List<Input> inputs, SpotMeasurementMethod inputMethod,
			String inputQuantity) {
		testBin = bin == null ? "" : bin;
		testInputs = inputs;
		testInputMethod = inputMethod;
		testInputQuantity = inputQuantity;
		testTarget = new Target(0, "1: " + results, results,
				FractionSession.measurementsDirectory(results, inputMethod == null ? acceptedMethod : inputMethod, testBin),
				null);
		refreshInputStatus();
		refreshActionStates();
	}

	private void setQuantities() {
		boolean was = updating;
		updating = true;
		String previous = (String) quantity.getSelectedItem();
		quantity.removeAllItems();
		SpotMeasurementMethod selected = (SpotMeasurementMethod) method.getSelectedItem();
		Set<String> ids = new LinkedHashSet<>();
		if (selected != null)
			ids.addAll(quantityCatalog(selected));
		Experiment exp = loadedExperiment();
		if (exp != null && selected != null)
			for (Spot spot : exp.getSpots().getSpotList()) {
				SpotMethodResult result = spot.getMethodMeasurements().get(selected);
				if (result != null)
					ids.addAll(result.getQuantities().keySet());
			}
		ids.remove("background");
		for (String id : ids)
			quantity.addItem(id);
		if (previous != null && ids.contains(previous))
			quantity.setSelectedItem(previous);
		acceptedMethod = selected;
		acceptedQuantity = (String) quantity.getSelectedItem();
		updating = was;
		method.repaint();
		quantity.repaint();
	}

	/** Fraction inputs for one acquisition method. Background is not a fraction source. */
	static List<String> quantityCatalog(SpotMeasurementMethod method) {
		if (method == SpotMeasurementMethod.FILTER)
			return Arrays.asList("thresholded_signal", "fly_pixel_excluded_signal");
		if (method == SpotMeasurementMethod.COLOR)
			return Arrays.asList("grey_signal", "selected_area");
		if (method == SpotMeasurementMethod.VERTICAL_LINE)
			return Arrays.asList("green_height", "row_fraction", "color_integral");
		return Arrays.asList("signal_fraction", "visible_signal_fraction");
	}

	private Experiment loadedExperiment() {
		if (parent == null || parent.expListComboLazy.getSelectedIndex() < 0)
			return null;
		return parent.expListComboLazy.getItemAtNoLoad(parent.expListComboLazy.getSelectedIndex());
	}

	private boolean methodAvailable(SpotMeasurementMethod candidate) {
		Experiment exp = loadedExperiment();
		return exp == null || plugins.fmp.multiSPOTS.dlg.measure.MeasureChartsPanel.methodHasSamples(exp, candidate);
	}

	private boolean quantityAvailable(String id) {
		Experiment exp = loadedExperiment();
		return exp == null
				|| plugins.fmp.multiSPOTS.dlg.measure.MeasureChartsPanel.quantityHasSamples(exp,
						(SpotMeasurementMethod) method.getSelectedItem(), id);
	}

	private DefaultListCellRenderer availabilityRenderer(java.util.function.Predicate<Object> available) {
		return new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;

			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
					boolean focus) {
				Component rendered = super.getListCellRendererComponent(list, label(value), index, selected, focus);
				if (!selected)
					rendered.setForeground(available.test(value) ? list.getForeground() : Color.GRAY);
				return rendered;
			}
		};
	}

	Settings controls() {
		try {
			baselineStart.commitEdit();
			baselineEnd.commitEdit();
			tolerance.commitEdit();
			maximumGap.commitEdit();
			median.commitEdit();
		} catch (java.text.ParseException ex) {
			throw new IllegalArgumentException("Enter a valid number in the settings fields", ex);
		}
		return new Settings((GapPolicy) similar.getSelectedItem(), (GapPolicy) changing.getSelectedItem(),
				(TailPolicy) tail.getSelectedItem(), ((Number) maximumGap.getValue()).doubleValue() * 60,
				(Tolerance) toleranceMode.getSelectedItem(), ((Number) tolerance.getValue()).doubleValue(),
				((Number) median.getValue()).intValue(), (Illumination) illumination.getSelectedItem(),
				(ReferenceEstimation) referenceEstimation.getSelectedItem(),
				((Number) baselineStart.getValue()).doubleValue() * 60,
				((Number) baselineEnd.getValue()).doubleValue() * 60);
	}

	private void syncBaselineControls() {
		boolean enabled = !busy && referenceEstimation.getSelectedItem() == ReferenceEstimation.BASELINE_MEDIAN;
		baselineStart.setEnabled(enabled);
		baselineEnd.setEnabled(enabled);
		String why = enabled ? "Choose a verified intact period before feeding. At least three valid observations and a positive median are required."
				: "The baseline period is used only by the baseline-median estimator.";
		baselineStart.setToolTipText(why);
		baselineEnd.setToolTipText(why);
	}

	private void syncTolerance() {
		boolean robust = toleranceMode.getSelectedItem() == Tolerance.ROBUST_NOISE;
		tolerance.setEnabled(!busy && !robust);
		tolerance.setToolTipText(robust
				? "Disabled while tolerance is estimated from adjacent valid samples (at least five pairs)."
				: "Percentage is relative to the fixed initial reference. Absolute tolerance uses measurement units.");
	}

	private void readControls(Settings settings) {
		boolean was = updating;
		updating = true;
		similar.setSelectedItem(settings.similarGap);
		changing.setSelectedItem(settings.changingGap);
		tail.setSelectedItem(settings.tail);
		maximumGap.setValue(settings.maximumGapSeconds / 60);
		toleranceMode.setSelectedItem(settings.toleranceMode);
		tolerance.setValue(settings.tolerance);
		median.setValue(settings.medianRadius);
		illumination.setSelectedItem(settings.illumination);
		referenceEstimation.setSelectedItem(settings.referenceEstimation);
		baselineStart.setValue(settings.baselineStartSeconds / 60);
		baselineEnd.setValue(settings.baselineEndSeconds / 60);
		if (settings.referenceEstimation != ReferenceEstimation.INITIAL_OBSERVATION)
			showAdvancedReference.setSelected(true);
		if (settings.medianRadius > 0 || settings.illumination != Illumination.NONE)
			showAdvancedOcclusion.setSelected(true);
		advancedReference.setVisible(showAdvancedReference.isSelected());
		advancedOcclusion.setVisible(showAdvancedOcclusion.isSelected());
		syncBaselineControls();
		syncTolerance();
		updating = was;
	}

	private Key selection() {
		String selectedQuantity = (String) quantity.getSelectedItem();
		if (selectedQuantity == null)
			selectedQuantity = acceptedQuantity == null ? "signal" : acceptedQuantity;
		SpotMeasurementMethod selectedMethod = (SpotMeasurementMethod) method.getSelectedItem();
		if (selectedMethod == null)
			selectedMethod = acceptedMethod == null ? SpotMeasurementMethod.FILTER : acceptedMethod;
		return new Key(selectedMethod, selectedQuantity, "");
	}

	static final class Target {
		final int index;
		final String label;
		final Path results;
		final Path measures;
		final Experiment experiment;

		Target(int index, String label, Path results, Path measures, Experiment experiment) {
			this.index = index;
			this.label = label;
			this.results = results;
			this.measures = measures;
			this.experiment = experiment;
		}
	}

	Target target(int index, SpotMeasurementMethod selected) {
		if (parent == null) {
			if (testTarget == null)
				throw new IllegalArgumentException("Choose an experiment");
			return new Target(testTarget.index, testTarget.label, testTarget.results,
					FractionSession.measurementsDirectory(testTarget.results, selected, testBin), testTarget.experiment);
		}
		if (index < 0 || index >= parent.expListComboLazy.getItemCount())
			throw new IllegalArgumentException("Choose an experiment");
		Experiment exp = parent.expListComboLazy.getItemAtNoLoad(index);
		if (exp == null || exp.getResultsDirectory() == null)
			throw new IllegalArgumentException("Experiment has no results directory");
		Path results = Paths.get(exp.getResultsDirectory());
		String bin = "";
		if (selected.isKymographDerived()) {
			bin = parent.expListComboLazy.expListBinSubDirectory;
			if (bin == null || bin.isEmpty()) {
				if (exp instanceof LazyExperiment)
					bin = ((LazyExperiment) exp).getMetadata().getBinDirectory();
				else if (exp.getKymosBinFullDirectory() != null)
					bin = exp.getKymosBinFullDirectory();
			}
		}
		return new Target(index, (index + 1) + ": " + results, results,
				FractionSession.measurementsDirectory(results, selected, bin), exp);
	}

	private Target safeTarget(int index, SpotMeasurementMethod selected) {
		try {
			if (selected == null)
				return null;
			return target(index, selected);
		} catch (RuntimeException ex) {
			return null;
		}
	}

	private Target saveTarget() {
		if (current != null)
			return current.target;
		return safeTarget(parent == null ? 0 : acceptedExperimentIndex,
				acceptedMethod == null ? (SpotMeasurementMethod) method.getSelectedItem() : acceptedMethod);
	}

	private Target targetForSelection() {
		return target(parent == null ? 0 : parent.expListComboLazy.getSelectedIndex(),
				(SpotMeasurementMethod) method.getSelectedItem());
	}

	static final class State {
		final Target target;
		final Key selection;
		final SpotFractionPlan plan;
		final List<Input> inputs;
		final List<Row> rows;
		final List<Group> groups;

		State(Target target, Key selection, SpotFractionPlan plan, List<Input> inputs, List<Row> rows) {
			this.target = target;
			this.selection = selection;
			this.plan = plan;
			this.inputs = inputs;
			this.rows = rows;
			this.groups = SpotFractionAggregation.build(inputs, rows, selection, plan);
		}
	}

	private List<Input> inputs(Target target, SpotMeasurementMethod selected, String selectedQuantity, boolean current)
			throws Exception {
		List<Input> loaded = baseInputs(target, selected, selectedQuantity, current);
		Map<String, SpotConsumptionEvent> persisted = SpotConsumptionEventsCsv.read(target.results.resolve("SpotsDescription.csv"));
		List<Input> result = new ArrayList<>();
		for (Input input : loaded) {
			SpotConsumptionEvent event = pendingEvents.containsKey(input.name) ? pendingEvents.get(input.name)
					: java.nio.file.Files.isRegularFile(target.results.resolve("SpotsDescription.csv")) ? persisted.get(input.name) : input.consumptionEvent;
			result.add(new Input(input, event));
		}
		return result;
	}

	private List<Input> baseInputs(Target target, SpotMeasurementMethod selected, String selectedQuantity, boolean current)
			throws Exception {
		if (testInputs != null && selected == testInputMethod && selectedQuantity.equals(testInputQuantity))
			return testInputs;
		if (current && target.experiment != null && target.experiment.getSpots().getSpotList().stream()
				.anyMatch(s -> s.getMethodMeasurements().get(selected) != null
						&& s.getMethodMeasurements().get(selected).getQuantities().containsKey(selectedQuantity)))
			return SpotFractionData.fromSpots(target.experiment.getSpots().getSpotList(), selected);
		return SpotFractionData.read(target.results, target.measures, selected, selectedQuantity);
	}

	private void preview() {
		run(new Task() {
			@Override
			State execute() throws Exception {
				previewNow();
				return current;
			}

			@Override
			void complete(State state) {
			}
		}, false);
	}

	private void save() {
		run(new Task() {
			@Override
			State execute() throws Exception {
				saveNow(selection(), saveTarget());
				return current;
			}

			@Override
			void complete(State state) {
			}
		}, false);
	}

	private void previewNow() throws Exception {
		stashConsumption(referenceSpot);
		Key key = selection();
		Computed computed = compute(key, targetForSelection());
		pendingSettings.clear();
		runOnEdt(() -> {
			show(computed.state);
			status.setText("Preview updated the working calculation. Nothing was written to disk.");
		});
	}

	private void saveNow(Key key, Target target) throws Exception {
		stashConsumption(referenceSpot);
		if (!consumptionDrafts.isEmpty()) throw new IllegalArgumentException("Validate the edited consumption observation before saving, or restore its fields to discard the draft.");
		Computed computed = compute(key, target);
		Path descriptions = target.results.resolve("SpotsDescription.csv");
		SpotFractionPlan toSave = FractionSession.mergeSelection(SpotFractionStore.read(target.measures), computed.plan, key);
		Map<String, SpotConsumptionEvent> before = SpotConsumptionEventsCsv.read(descriptions);
		Map<String, SpotConsumptionEvent> rollback = new LinkedHashMap<>();
		for (String name : pendingEvents.keySet()) rollback.put(name, before.get(name));
		SpotConsumptionEventsCsv.update(descriptions, pendingEvents);
		try { SpotFractionStore.write(target.measures, toSave); }
		catch (Exception ex) {
			try { SpotConsumptionEventsCsv.update(descriptions, rollback); }
			catch (Exception rollbackError) { ex.addSuppressed(rollbackError); throw new java.io.IOException("Saving settings failed and restoring the previous consumption observations also failed. Edits remain in this workspace; retry Save. " + rollbackError.getMessage(), ex); }
			throw ex;
		}
		savedPlan = SpotFractionStore.read(target.measures);
		pendingSettings.clear();
		referenceDrafts.clear();
		if (target.experiment != null) for (Map.Entry<String, SpotConsumptionEvent> entry : pendingEvents.entrySet()) {
			Spot spot = target.experiment.getSpots().findSpotByName(entry.getKey());
			if (spot != null) spot.getProperties().setConsumptionEvent(entry.getValue());
		}
		pendingEvents.clear();
		formBaseline = computed.plan.settingsFor(key);
		runOnEdt(() -> {
			show(computed.state);
			status.setText("Saved fraction settings, references and consumption observations. Primary measurements were not modified.");
		});
	}

	private Computed compute(Key key, Target target) throws Exception {
		if (target == null || key == null)
			throw new IllegalArgumentException("Choose an experiment before calculating fractions");
		Row selected = selectedRow();
		if (spotOverride.isSelected() && selected == null)
			throw new IllegalArgumentException("Select a spot before using settings for that spot only");
		Settings chosen = controls();
		Key settingKey = key.forSpot(spotOverride.isSelected() && selected != null ? selected.input.name : "");
		if (controlsKey != null && !controlsKey.equals(settingKey))
			pendingSettings.remove(controlsKey);
		controlsKey = settingKey;
		boolean reuseWorkingPlan = current != null && current.target.measures.equals(target.measures) && current.selection.equals(key);
		SpotFractionPlan base = reuseWorkingPlan ? current.plan.copy() : SpotFractionStore.read(target.measures);
		// Compare a fresh preview with the file it actually loaded, not an absent baseline.
		if (!reuseWorkingPlan) savedPlan = base.copy();
		for (Map.Entry<Key, Settings> entry : pendingSettings.entrySet())
			if (entry.getKey().method == key.method && entry.getKey().quantity.equals(key.quantity)
					&& !entry.getKey().equals(settingKey))
				base.settings.put(entry.getKey(), entry.getValue());
		base.settings.put(settingKey, chosen);
		List<Input> loaded = inputs(target, key.method, key.quantity, true);
		List<Row> rows = SpotFractionCalculator.calculate(loaded, key, base);
		return new Computed(new State(target, key, base, loaded, rows), base);
	}

	private static final class Computed {
		final State state;
		final SpotFractionPlan plan;

		Computed(State state, SpotFractionPlan plan) {
			this.state = state;
			this.plan = plan;
		}
	}

	static SpotFractionPlan mergeSelection(SpotFractionPlan saved, SpotFractionPlan preview, Key key) {
		return FractionSession.mergeSelection(saved, preview, key);
	}

	private void restoreSaved() {
		Key key = selection();
		Target target = saveTarget();
		if (!resolveUnsaved("Restore saved fraction settings and references", key, target, false))
			return;
		run(new Task() {
			@Override
			State execute() throws Exception {
				loadFromDisk(target, key);
				return current;
			}

			@Override
			void complete(State state) {
			}
		}, false);
	}

	private void loadFromDisk(Target target, Key key) throws Exception {
		pendingEvents.clear();
		consumptionDrafts.clear();
		SpotFractionPlan disk = SpotFractionStore.read(target.measures);
		List<Input> loaded = inputs(target, key.method, key.quantity, true);
		SpotFractionPlan plan = disk.copy();
		List<Row> rows = SpotFractionCalculator.calculate(loaded, key, plan);
		savedPlan = disk.copy();
		pendingSettings.clear();
		referenceDrafts.clear();
		pendingChartPick = null;
		formBaseline = plan.settingsFor(key);
		State restored = new State(target, key, plan, loaded, rows);
		runOnEdt(() -> {
			show(restored);
			status.setText(isUnsaved()
					? "Restored the file. The working calculation still differs from it until you save."
					: "Restored saved fraction settings and references.");
		});
	}

	private List<Target> range(SpotMeasurementMethod selected) {
		int lo = ((Number) first.getValue()).intValue();
		int hi = ((Number) last.getValue()).intValue();
		if (parent == null) {
			if (testTarget != null && lo == 1 && hi == 1)
				return Collections.singletonList(target(0, selected));
			throw new IllegalArgumentException("Choose a valid inclusive experiment range");
		}
		if (lo < 1 || hi < lo || hi > parent.expListComboLazy.getItemCount())
			throw new IllegalArgumentException("Choose a valid inclusive experiment range");
		List<Target> targets = new ArrayList<>();
		for (int i = lo - 1; i <= hi - 1; i++)
			targets.add(target(i, selected));
		return targets;
	}

	private void batch() {
		try {
			if (spotOverride.isSelected())
				throw new IllegalArgumentException(
						"Turn off selected-spot settings before applying to an experiment range");
			Key key = selection();
			if (!resolveUnsaved("Apply settings to the experiment range", key, saveTarget(), true))
				return;
			Settings chosen = controls();
			List<Target> targets = range(key.method);
			run(new Task() {
				String summary;

				@Override
				State execute() {
					summary = executeBatch(targets, key, chosen, () -> cancelRequested);
					return null;
				}

				@Override
				void complete(State unused) {
					report.setText(summary);
					mainTabs.setSelectedIndex(2);
					status.setText(summary.startsWith("Stopped")
							? "Stopped after the current experiment; completed work is saved."
							: "Batch completed. See the batch report and saved review list.");
					reloadBatchSelection(targets, key);
				}
			}, true);
		} catch (RuntimeException ex) {
			error(ex);
		}
	}

	String executeBatch(List<Target> targets, Key key, Settings chosen, BooleanSupplier stopRequested) {
		StringBuilder text = new StringBuilder();
		int saved = 0;
		int pending = 0;
		boolean stopped = false;
		for (Target target : targets) {
			if (stopRequested.getAsBoolean()) {
				stopped = true;
				break;
			}
			try {
				SpotFractionPlan plan = SpotFractionStore.read(target.measures);
				plan.settings.put(key, chosen);
				SpotFractionCalculator.calculate(inputs(target, key.method, key.quantity, false), key, plan);
				SpotFractionStore.write(target.measures, plan);
				saved++;
				pending += plan.review.size();
				text.append(target.label).append(": saved; ").append(plan.review.size()).append(" pending items\n");
			} catch (Exception ex) {
				text.append(target.label).append(": FAILED - ").append(ex.getMessage()).append('\n');
			}
		}
		String prefix = stopped ? "Stopped after the current experiment; completed work is saved.\n"
				: "Batch completed.\n";
		return prefix + "Saved " + saved + "/" + targets.size() + " experiments; " + pending + " review items.\n" + text;
	}

	private void reloadBatchSelection(List<Target> targets, Key key) {
		try {
			Target selected = targetForSelection();
			for (Target target : targets)
				if (target.measures.equals(selected.measures)) {
					loadFromDisk(selected, key);
					return;
				}
		} catch (Exception ex) {
			error(ex);
		}
	}

	static final class SavedReview {
		final Target target;
		final Review review;

		SavedReview(Target target, Review review) {
			this.target = target;
			this.review = review;
		}
	}

	private void loadReviewList() {
		try {
			List<Target> targets = range((SpotMeasurementMethod) method.getSelectedItem());
			run(new Task() {
				List<SavedReview> collected;
				String failures;

				@Override
				State execute() {
					StringBuilder errors = new StringBuilder();
					collected = collectReviews(targets, errors);
					failures = errors.toString();
					return null;
				}

				@Override
				void complete(State unused) {
					savedReviews = collected;
					reviewModel.setRowCount(0);
					for (SavedReview item : collected)
						reviewModel.addRow(new Object[] { item.target.label, item.review.key.spot,
								label(item.review.key.method), item.review.key.quantity, item.review.reason });
					status.setText(collected.size()
							+ " saved review items. No images or primary series were loaded.");
					if (!failures.isEmpty()) {
						report.setText(failures);
						status.setText("Review list loaded with read errors. See the batch report.");
					}
					mainTabs.setSelectedIndex(2);
				}
			}, false);
		} catch (RuntimeException ex) {
			error(ex);
		}
	}

	List<SavedReview> collectReviews(List<Target> targets, StringBuilder failures) {
		List<SavedReview> collected = new ArrayList<>();
		Set<Path> seen = new LinkedHashSet<>();
		for (Target target : targets)
			for (Path directory : new Path[] { target.results, target.measures })
				if (seen.add(directory.toAbsolutePath().normalize())) {
					try {
						for (Review review : SpotFractionStore.read(directory).review)
							collected.add(new SavedReview(target, review));
					} catch (Exception ex) {
						failures.append(directory).append(": ").append(ex.getMessage()).append('\n');
					}
				}
		return collected;
	}

	private void openReview() {
		int index = reviews.getSelectedRow();
		if (index < 0)
			return;
		SavedReview selected = savedReviews.get(reviews.convertRowIndexToModel(index));
		Key previous = current != null ? current.selection : selection();
		if (!resolveUnsaved("Open a saved review item", previous, saveTarget(), false))
			return;
		if (parent != null)
			parent.expListComboLazy.setSelectedIndex(selected.target.index);
		updating = true;
		method.setSelectedItem(selected.review.key.method);
		if (((DefaultComboBoxModel<String>) quantity.getModel()).getIndexOf(selected.review.key.quantity) < 0)
			quantity.addItem(selected.review.key.quantity);
		quantity.setSelectedItem(selected.review.key.quantity);
		acceptedMethod = selected.review.key.method;
		acceptedQuantity = selected.review.key.quantity;
		acceptedExperimentIndex = parent == null ? selected.target.index : parent.expListComboLazy.getSelectedIndex();
		updating = false;
		showSelectedMeasureOnCharts();
		reviewSpotToSelect = selected.review.key.spot;
		Key key = new Key(selected.review.key.method, selected.review.key.quantity, "");
		run(new Task() {
			@Override
			State execute() throws Exception {
				loadFromDisk(selected.target, key);
				return current;
			}

			@Override
			void complete(State state) {
				showStep(Step.REVIEW);
				mainTabs.setSelectedIndex(0);
			}
		}, false);
	}

	private Row selectedRow() {
		return rowByName(selectedSpotName());
	}

	private String selectedSpotName() {
		int index = spots.getSelectedRow();
		return index >= 0 ? String.valueOf(spotModel.getValueAt(spots.convertRowIndexToModel(index), 0))
				: (String) spotPicker.getSelectedItem();
	}

	private Row rowByName(String name) {
		if (current == null || name == null)
			return null;
		for (Row row : current.rows)
			if (row.input.name.equals(name))
				return row;
		return null;
	}

	private boolean hasLocalSpot(String name) {
		for (int i = 0; i < spotModel.getRowCount(); i++) if (name.equals(spotModel.getValueAt(i, 0))) return true;
		return false;
	}

	private List<String> localReasons(String name) {
		Set<String> reasons = new LinkedHashSet<>();
		if (current != null) for (Review item : current.plan.review)
			if (item.key.method == current.selection.method && item.key.quantity.equals(current.selection.quantity)
					&& item.key.spot.equals(name)) reasons.add(item.reason);
		return new ArrayList<>(reasons);
	}

	private Step reviewDestination(String name) {
		if (rowByName(name) == null) return Step.REVIEW;
		if (optionalEstimate(name)) return Step.REFERENCE;
		for (String reason : localReasons(name)) if (!FractionSession.occlusionIssue(reason)) return Step.REFERENCE;
		return Step.OCCLUSION;
	}

	private void filterSpotRows() {
		spotSorter.setRowFilter(spotFilter.getSelectedIndex() != 2 ? new RowFilter<DefaultTableModel, Integer>() {
			@Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
				String name = entry.getStringValue(0);
				return spotFilter.getSelectedIndex() == 0 ? !localReasons(name).isEmpty() : optionalEstimate(name);
			}
		} : null);
		int pending = 0, defined = 0, estimates = 0, optional = 0, excluded = 0, full = 0, events = 0;
		for (int i = 0; i < spotModel.getRowCount(); i++) {
			String name = String.valueOf(spotModel.getValueAt(i, 0));
			Reference ref = decision(name);
			Input input = selectedInput(name);
			if (input != null && !input.preconsumed && input.consumptionEvent != null) events++;
			if (!localReasons(name).isEmpty()) pending++;
			if (ref != null && ref.kind == ReferenceKind.FULLY_CONSUMED) full++;
			else if (ref != null && ref.kind == ReferenceKind.FAILED_DEPOSIT) excluded++;
			else if (ref != null && ref.status == ReferenceStatus.DEFINED) defined++;
			else if (ref != null && ref.status == ReferenceStatus.ESTIMATED) estimates++;
			if (optionalEstimate(name)) optional++;
		}
		reviewSummary.setText(current == null ? "Preview calculation to find spots needing review."
				: spotModel.getRowCount() == 0 ? "No spots available for review. Check the selected primary measurements and spot definitions."
				: pending + " required · " + optional + " optional estimates · " + defined + " defined · " + estimates + " estimated · " + full + " fully consumed · " + excluded + " excluded · " + events + " consumption observations");
		reviewSummary.setToolTipText("Required: undefined references or other processing problems. Optional: usable estimates not yet examined by a user. Automatic results remain unreviewed.");
	}

	private Reference decision(String name) { return current == null ? null : current.plan.references.get(current.selection.forSpot(name == null ? "" : name)); }
	private boolean optionalEstimate(String name) {
		Reference ref = decision(name);
		Input input = selectedInput(name);
		if (input != null && input.consumptionEvent != null) return false;
		return ref != null && ref.status == ReferenceStatus.ESTIMATED && !ref.reviewedByUser && localReasons(name).isEmpty();
	}
	private boolean reviewable(String name) { return !localReasons(name).isEmpty() || optionalEstimate(name); }
	private boolean inActiveQueue(String name) {
		return spotFilter.getSelectedIndex() == 0 ? !localReasons(name).isEmpty()
				: spotFilter.getSelectedIndex() == 1 ? optionalEstimate(name) : reviewable(name);
	}

	private void applySpotFilter() {
		String keep = selectedSpotName();
		boolean was = updating;
		updating = true;
		filterSpotRows();
		updating = was;
		if (!inActiveQueue(keep)) {
			String first = firstUnresolved(null);
			if (first != null) keep = first;
		}
		if (keep != null) selectSpotByName(keep);
		refreshActionStates();
	}

	/** Walk in displayed order, wrapping once; navigating never approves or discards a decision. */
	private String firstUnresolved(String after) {
		int count = spots.getRowCount(), start = -1;
		for (int i = 0; i < count; i++) if (Objects.equals(after, spots.getValueAt(i, 0))) start = i;
		for (int offset = 1; offset <= count; offset++) {
			int i = (start + offset) % count;
			String name = String.valueOf(spots.getValueAt(i, 0));
			if (!name.equals(after) && inActiveQueue(name)) return name;
		}
		return null;
	}

	private void reviewSelectedSpot() {
		if (busy || current == null) return;
		String name = selectedSpotName();
		if (name == null) return;
		if (!spotChartFollowsSelection)
			presentSelectedSpot();
		if (!reviewable(name)) return;
		mainTabs.setSelectedIndex(0);
		showStep(reviewDestination(name));
		if (localReasons(name).stream().anyMatch(reason -> reason.toLowerCase(Locale.ROOT).contains("illumination")
				|| reason.toLowerCase(Locale.ROOT).contains("noise"))) {
			showAdvancedOcclusion.setSelected(true); advancedOcclusion.setVisible(true);
		}
		showReviewTask(name);
	}

	private void nextUnresolvedSpot() {
		if (busy) return;
		String next = firstUnresolved(selectedSpotName());
		if (next == null) return;
		selectSpotByName(next);
		reviewSelectedSpot();
	}

	private void showReviewTask(String name) {
		List<String> reasons = localReasons(name);
		if (optionalEstimate(name)) reasons = Collections.singletonList("Usable estimated reference: " + decision(name).source);
		reviewTask.setVisible(!reasons.isEmpty());
		if (!reasons.isEmpty()) {
			Step destination = reviewDestination(name);
			String action = destination == Step.REVIEW ? "Collect the missing measurements in their collection subsection, then preview again."
					: optionalEstimate(name) ? "Inspect the observations. If satisfactory, Mark reviewed; the reference remains estimated. Otherwise choose or justify another reference."
					: destination == Step.REFERENCE ? "Inspect the proposed initial reference and choose the appropriate situation. Approve a justified reference or identify a failed deposit."
					: "Inspect the gaps or correction diagnostics. Adjust the relevant settings, then Preview calculation.";
			reviewTask.setText((optionalEstimate(name) ? "Optional review — " : "Required review — ") + name + ": " + reasons.get(0)
					+ (reasons.size() > 1 ? " (" + (reasons.size() - 1) + " more issues in Review fractions)" : "") + "\n" + action);
			reviewTask.setToolTipText(String.join("; ", reasons));
		}
	}

	private void show(State state) {
		if (!SwingUtilities.isEventDispatchThread()) {
			runOnEdt(() -> show(state));
			return;
		}
		String keep = reviewSpotToSelect != null ? reviewSpotToSelect : referenceSpot;
		reviewSpotToSelect = null;
		updating = true;
		current = state;
		spots.clearSelection();
		spotModel.setRowCount(0);
		issueModel.setRowCount(0);
		context.setText("Experiment " + (state.target.index + 1) + " | " + label(state.selection.method) + " | "
				+ state.selection.quantity + " | " + state.rows.size() + (state.rows.size() == 1 ? " spot" : " spots") + " in the last preview");
		context.setToolTipText(state.target.label + " | " + state.target.measures);
		for (Input input : state.inputs) {
			Row row = rowByName(input.name);
			Reference ref = state.plan.references.get(state.selection.forSpot(input.name));
			if (ref != null && ref.kind == ReferenceKind.FULLY_CONSUMED) referenceDrafts.remove(input.name);
			List<String> reasons = localReasons(input.name);
			boolean excluded = ref != null && ref.kind == ReferenceKind.FAILED_DEPOSIT;
			spotModel.addRow(new Object[] { input.name, input.cage, ref == null ? ReferenceStatus.NOT_DEFINED : ref.status,
					reasons.isEmpty() ? input.consumptionEvent != null ? input.consumptionEvent.describe() : ref == null ? "No measurements" : ref.source : String.join("; ", reasons),
					reasons.isEmpty() ? optionalEstimate(input.name) ? "Optional reference review" : "Informational"
							: row == null ? "Collect measurements" : reviewDestination(input.name) == Step.REFERENCE ? "Review reference" : "Review occlusions",
					ref == null || !Double.isFinite(ref.value) || excluded ? null : ref.value, input.consumptionEvent != null || ref != null && ref.reviewedByUser ? "Yes" : "No" });
			for (String reason : reasons) issueModel.addRow(new Object[] { input.name, reason });
		}
		spotPicker.removeAllItems();
		for (Input input : state.inputs) spotPicker.addItem(input.name);
		aggregateGroup.removeAllItems();
		for (Group group : state.groups)
			aggregateGroup.addItem(group);
		filterSpotRows();
		String chosen = keep;
		if (chosen == null || !hasLocalSpot(chosen)) {
			chosen = firstUnresolved(null);
			if (chosen == null && !state.inputs.isEmpty()) chosen = state.inputs.get(0).name;
		}
		updating = false;
		updateAggregateChart();
		suppressSpotPresentation = true;
		try {
			if (chosen != null) {
				selectSpotByName(chosen);
			} else {
				referenceSpot = null;
				refreshGaps(null);
				updateReferenceGuidance();
				individualChart.setChart(null);
				diagnosticsChart.setChart(null);
				referenceStatus.setText("No primary measurements for this selection. Collect them before calculating.");
				spotStatus.setText("No spot selected");
				refreshActionStates();
			}
		} finally {
			suppressSpotPresentation = false;
		}
		refreshInputStatus();
	}

	private void selectionChanged() {
		Row row = selectedRow();
		String name = selectedSpotName();
		boolean differentSpot = !Objects.equals(referenceSpot, name);
		if (referenceSpot != null && !referenceSpot.equals(name)) {
			stashConsumption(referenceSpot);
			stashReference(referenceSpot);
		}
		referenceSpot = name;
		loadConsumption(name);
		retargetSettings(activeSettingsKey());
		loadReferenceFields(row);
		if (differentSpot) {
			Input input = selectedInput(name);
			referenceSituation.setSelectedItem(input != null && !input.preconsumed && input.consumptionEvent != null
					? input.consumptionEvent.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION ? ReferenceSituation.NO_CONSUMPTION : ReferenceSituation.CONSUMED_LATER
					: row == null && decision(name) != null && decision(name).kind == ReferenceKind.FULLY_CONSUMED
					? ReferenceSituation.FULLY_CONSUMED : situationFor(row));
		}
		boolean was = updating;
		updating = true;
		spotPicker.setSelectedItem(name);
		updating = was;
		updateChart();
		describeSelection(row);
		showReviewTask(name);
		updateReferenceGuidance();
		refreshGaps(row);
		refreshActionStates();
		spotChartFollowsSelection = false;
		if (spotFilter.getSelectedIndex() == 0)
			presentSelectedSpot();
	}

	private void describeSelection(Row row) {
		if (row == null) {
			Input input = selectedInput(selectedSpotName());
			if (input != null && !input.preconsumed && input.consumptionEvent != null) {
				spotStatus.setText(input.name + " | " + input.consumptionEvent.describe() + " | No individual measurement timeline");
					referenceStatus.setText("User reviewed: yes. The declaration contributes on its stated scope to aggregate timelines; other unavailable coverage stays unknown.");
				return;
			}
			Reference ref = decision(selectedSpotName());
			boolean full = ref != null && ref.kind == ReferenceKind.FULLY_CONSUMED;
			spotStatus.setText(full ? selectedSpotName() + " | Fully consumed (user tag); no recorded timeline for this method"
					: selectedSpotName() == null ? "No spot selected" : selectedSpotName() + " | Primary measurements unavailable");
			referenceStatus.setText(full ? "User reviewed: yes. Reference not required." : " ");
			return;
		}
		String state = spotState(row);
		spotStatus.setText(row.input.name + " | cage " + row.input.cage + " | " + state
				+ (row.issues.isEmpty() ? "" : " | " + String.join("; ", row.issues)));
		referenceStatus.setText(describeReference(row));
		referenceStatus.setToolTipText(row.reference == null ? null : row.reference.source);
	}

	private static String spotState(Row row) {
		if (row.fullyConsumed) return "Fully consumed before first image — user reviewed; reference not required";
		if (row.input.consumptionEvent != null && row.issues.isEmpty()) return row.input.consumptionEvent.describe();
		if (row.excluded)
			return "Excluded deposit";
		if (!row.issues.isEmpty())
			return "Needs review";
		return row.referenceStatus + " | User reviewed: " + (row.reviewedByUser ? "yes" : "no");
	}

	private static String describeReference(Row row) {
		Reference ref = row.reference;
		if (!row.fullyConsumed && row.input.consumptionEvent != null) return row.input.consumptionEvent.describe()
				+ ". Reference: " + row.referenceStatus + ". User reviewed: yes. Outside the declaration, unavailable fractions stay unknown.";
		if (row.excluded)
			return "Excluded - failed deposit. It is omitted from aggregates and is not consumption.";
		if (row.fullyConsumed) return "User declared fully consumed before first image: consumed = 1, remaining = 0. Reference not required.";
		if (ref == null)
			return "Unresolved - no initial reference yet.";
		if (ref.status == ReferenceStatus.NOT_DEFINED) return "Reference not defined | User reviewed: " + (ref.reviewedByUser ? "yes" : "no") + ". A candidate value alone is not a usable reference.";
		String approval = ref.reviewedByUser ? "reviewed by user" : "not reviewed by user";
		switch (ref.kind) {
		case INITIAL:
			return "Initial reference, " + approval + ". The first sample is the unconsumed deposit.";
		case DELAYED:
			return "Reasonably estimated from first clear view at " + ref.timeSeconds + " s, " + approval
					+ ". Earlier consumption is unknown; user review is optional.";
		case BORROWED:
			return "Borrowed reference, " + approval + ". Donors: " + ref.donors + ".";
		case PRECONSUMED:
			return "Pre-consumed estimate, " + approval + ". Donors: " + ref.donors + ".";
		case EXPLICIT:
			return "External reference, " + approval + ". Justification: " + ref.source;
		case OBSERVED_MAXIMUM:
			return "Maximum-observation estimate, " + approval + ". This is not the original unconsumed deposit.";
		case BASELINE_MEDIAN:
			return "Baseline-median estimate, " + approval + ". It uses the chosen period, not the first frame.";
		case AUTOMATIC_MEDIAN:
			return ref.source + ". Reference hmax=" + ref.value + ", empty level h0=" + ref.emptyLevel + "; " + approval + ".";
		default:
			return "Failed deposit.";
		}
	}

	private void loadReferenceFields(Row row) {
		boolean was = updating;
		updating = true;
		Draft draft = row == null ? null : referenceDrafts.get(row.input.name);
		if (draft != null) {
			referenceValue.setText(draft.value);
			referenceTime.setText(draft.time);
			referenceSource.setText(draft.source);
		} else if (row == null || row.reference == null || !Double.isFinite(row.reference.value) || row.reference.kind == ReferenceKind.FAILED_DEPOSIT) {
			referenceValue.setText("");
			referenceTime.setText(row == null || row.reference == null ? "0" : Double.toString(row.reference.timeSeconds));
			referenceSource.setText(row == null || row.reference == null ? "" : row.reference.source);
		} else {
			referenceValue.setText(Double.toString(row.reference.value));
			referenceTime.setText(Double.toString(row.reference.timeSeconds));
			referenceSource.setText(row.reference.source);
		}
		updating = was;
		if (draft != null)
			referenceStatus.setText(referenceStatus.getText()
					+ " Reference fields differ from the calculation until you approve them.");
	}

	private void stashReference(String name) {
		Row row = rowByName(name);
		if (row == null) return;
		Draft edited = new Draft(referenceValue.getText(), referenceTime.getText(), referenceSource.getText());
		if (row != null && edited.matches(row))
			referenceDrafts.remove(name);
		else
			referenceDrafts.put(name, edited);
	}

	private void updateChart() {
		Row row = selectedRow();
		if (row == null) { individualChart.setChart(null); diagnosticsChart.setChart(null); if (fractionCharts != null) fractionCharts.refreshChart(); return; }
		individualChart.setChart(rawMeasurements.isSelected() ? SpotFractionChart.createRaw(row)
				: SpotFractionChart.create(row, (SpotFractionChart.View) view.getSelectedItem(), connectSimilar.isSelected()));
		diagnosticsChart.setChart(
				SpotFractionChart.create(row, (SpotFractionChart.View) diagnosticView.getSelectedItem(), false));
		if (fractionCharts != null) fractionCharts.refreshChart();
	}

	private void updateAggregateChart() {
		Group group = (Group) aggregateGroup.getSelectedItem();
		aggregateChart.setChart(group == null ? null
				: SpotFractionAggregateChart.create(group,
						(SpotFractionAggregation.Measure) aggregateMeasure.getSelectedItem(), fractionRows(), true));
		if (fractionCharts != null) fractionCharts.refreshChart();
	}

	private Map<String, Input> inputMap() {
		Map<String, Input> map = new LinkedHashMap<>();
		for (Input input : current.inputs)
			map.put(input.name, input);
		return map;
	}

	private void approveReference() {
		Row row = selectedRow();
		if (row == null || current == null || row.fullyConsumed)
			return;
		try {
			double value = Double.parseDouble(referenceValue.getText().trim());
			double time = Double.parseDouble(referenceTime.getText().trim());
			ReferenceKind kind = row.reference != null && value == row.reference.value && time == row.reference.timeSeconds
					? row.reference.kind
					: ReferenceKind.EXPLICIT;
			if (kind == ReferenceKind.FAILED_DEPOSIT || kind == ReferenceKind.OBSERVED_MAXIMUM
					|| kind == ReferenceKind.BASELINE_MEDIAN || kind == ReferenceKind.AUTOMATIC_MEDIAN)
				kind = ReferenceKind.EXPLICIT;
			if (kind == ReferenceKind.INITIAL
					&& (row.input.result.getQuantity(row.key.quantity).getRawValues()[0] != value
							|| row.input.result.getQuantity(row.key.quantity).getEffectiveFlags()[0] != 0))
				kind = ReferenceKind.EXPLICIT;
			List<String> donors = row.reference != null
					&& (kind == ReferenceKind.BORROWED || kind == ReferenceKind.PRECONSUMED) ? row.reference.donors
							: Collections.emptyList();
			Reference updated = SpotFractionCalculator.reference(row.input, row.key.quantity, kind, value,
					time, referenceSource.getText().trim(), true, donors, inputMap());
			int selectedSample = Arrays.binarySearch(row.input.result.getTimesSeconds(), time);
			boolean pickedLater = selectedSample > 0 && row.input.result.getQuantity(row.key.quantity).getRawValues()[selectedSample] == value
					&& referenceSource.getText().startsWith("User-selected valid observation at sample ");
			if ((row.reference != null && row.reference.status == ReferenceStatus.ESTIMATED
					&& value == row.reference.value && time == row.reference.timeSeconds)
					|| pickedLater)
				updated = new Reference(updated.kind, updated.value, updated.timeSeconds, updated.source, true,
						updated.fingerprint, updated.donors, ReferenceStatus.ESTIMATED, true);
			if (row.reference != null) updated = updated.withEmptyLevel(row.reference.emptyLevel);
			current.plan.references.put(row.key, updated);
			referenceDrafts.remove(row.input.name);
			recalculateStaged("Reference validated in the working calculation. Save on Load/save to write it.");
		} catch (RuntimeException ex) {
			error(ex);
		}
	}

	private void resetReferenceDecisions() {
		if (busy || current == null) return;
		boolean all = resetReferenceScope.getSelectedIndex() == 1;
		String name = selectedSpotName();
		Input input = selectedInput(name);
		if (!all && (input == null || input.preconsumed)) return;
		Key selection = current.selection;
		current.plan.references.keySet().removeIf(key -> key.method == selection.method && key.quantity.equals(selection.quantity)
				&& (all || key.spot.equals(name)));
		current.plan.review.removeIf(review -> review.key.method == selection.method && review.key.quantity.equals(selection.quantity)
				&& (all || review.key.spot.equals(name)));
		if (all) referenceDrafts.clear(); else referenceDrafts.remove(name);
		pendingChartPick = null;
		recalculateStaged("Reset reference decisions for " + (all ? "all spots in this experiment" : name)
				+ " for the current method and quantity, then recalculated. Save or change experiment to retain the new decisions.");
	}

	private void markReviewed() {
		if (busy || current == null) return;
		String name = selectedSpotName();
		for (Input input : current.inputs) if (input.name.equals(name)) {
			current.plan.references.put(current.selection.forSpot(name), SpotFractionCalculator.markReviewed(input,
					current.selection.quantity, decision(name), inputMap()));
			recalculateStaged("Reference marked reviewed by user. Its defined/estimated/not-defined status is unchanged. Save to retain this decision.");
			return;
		}
	}

	private void borrow(boolean preconsumed) {
		Row row = selectedRow();
		if (row == null || current == null)
			return;
		List<String> candidates = new ArrayList<>();
		for (Row other : current.rows)
			if (!other.input.name.equals(row.input.name) && other.input.cage == row.input.cage && other.reference != null
					&& SpotFractionCalculator.canDonate(other.reference) && other.issues.isEmpty())
				candidates.add(other.input.name);
		if (candidates.isEmpty()) {
			error(new IllegalArgumentException("No approved initial-reference donors in this cage"));
			return;
		}
		List<String> descriptions = new ArrayList<>();
		for (String name : candidates)
			for (Row donor : current.rows)
				if (donor.input.name.equals(name))
					descriptions.add(name + " | reference " + donor.reference.value + " | " + donor.input.stimulus + " / "
							+ donor.input.concentration);
		JList<String> donorList = new JList<>(descriptions.toArray(new String[0]));
		for (int i = 0; i < candidates.size(); i++)
			for (Row donor : current.rows)
				if (donor.input.name.equals(candidates.get(i)) && Objects.equals(donor.input.stimulus, row.input.stimulus)
						&& Objects.equals(donor.input.concentration, row.input.concentration))
					donorList.addSelectionInterval(i, i);
		if (JOptionPane.showConfirmDialog(this, new JScrollPane(donorList), "Select comparable reference donors",
				JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION)
			return;
		List<String> chosen = new ArrayList<>();
		for (int index : donorList.getSelectedIndices())
			chosen.add(candidates.get(index));
		applyBorrow(row, chosen, preconsumed);
	}

	void applyBorrow(Row row, List<String> donors, boolean preconsumed) {
		try {
			current.plan.references.put(row.key,
					SpotFractionCalculator.borrow(row.input, row.key, donors, current.plan, inputMap(), preconsumed));
			referenceDrafts.remove(row.input.name);
			recalculateStaged("Borrowed reference validated in the working calculation. Donor names are kept. Save to write them.");
		} catch (RuntimeException ex) {
			error(ex);
		}
	}

	private void excludeDeposit() {
		Row row = selectedRow();
		if (row == null || current == null)
			return;
		current.plan.references.put(row.key, new Reference(ReferenceKind.FAILED_DEPOSIT, Double.NaN, 0,
				"User identified failed deposit", true, "", Collections.emptyList()));
		referenceDrafts.remove(row.input.name);
		recalculateStaged("Failed deposit excluded in the working calculation. Save to write that decision.");
	}

	private void removeOverride() {
		Row row = selectedRow();
		if (row == null || current == null)
			return;
		current.plan.settings.remove(row.key);
		pendingSettings.remove(row.key);
		updating = true;
		spotOverride.setSelected(false);
		updating = false;
		controlsKey = current.selection;
		readControls(current.plan.settingsFor(current.selection));
		recalculateStaged("Spot override removed from the working calculation. The spot uses the experiment settings.");
	}

	private void recalculateStaged(String message) {
		stashConsumption(referenceSpot);
		State staged = current;
		String name = selectedSpotName();
		run(new Task() {
			@Override
			State execute() {
				SpotFractionPlan plan = staged.plan.copy();
				List<Input> loaded = new ArrayList<>();
				for (Input input : staged.inputs) loaded.add(pendingEvents.containsKey(input.name)
						? new Input(input, pendingEvents.get(input.name)) : input);
				List<Row> rows = SpotFractionCalculator.calculate(loaded, staged.selection, plan);
				return new State(staged.target, staged.selection, plan, loaded, rows);
			}

			@Override
			void complete(State state) {
				reviewSpotToSelect = name;
				show(state);
				status.setText(message);
			}
		}, false);
	}

	boolean fillReferenceFromSample(Row row, int sample) {
		ChartPick pick = FractionSession.chartPick(row, sample);
		if (pick == null) {
			pendingChartPick = null;
			refreshActionStates();
			return false;
		}
		boolean was = updating;
		updating = true;
		referenceValue.setText(Double.toString(pick.raw));
		referenceTime.setText(Double.toString(pick.timeSeconds));
		referenceSource.setText(pick.source);
		updating = was;
		if (row.input != null)
			referenceDrafts.put(row.input.name, new Draft(referenceValue.getText(), referenceTime.getText(), pick.source));
		pendingChartPick = pick;
		referenceSituation.setSelectedItem(ReferenceSituation.OTHER);
		editReferenceFields.setSelected(true);
		referenceFields.setVisible(true);
		updateReferenceGuidance();
		status.setText("Reference fields hold the original measurement at sample " + (sample + 1)
				+ ". Open Find hmax and approve it to use it. The plotted fraction was not copied.");
		refreshActionStates();
		return true;
	}

	private void openReferenceFromChart() {
		mainTabs.setSelectedIndex(0);
		showStep(Step.REFERENCE);
	}

	private Input selectedInput(String name) {
		if (current != null) for (Input input : current.inputs) if (input.name.equals(name)) return input;
		return null;
	}

	private static final class ConsumptionDraft {
		final int image;
		final int lastImage;
		final boolean whole;
		final boolean accept;
		final boolean zero;
		final String comment;
		ConsumptionDraft(int image, int lastImage, boolean whole, boolean accept, boolean zero, String comment) {
			this.image = image; this.lastImage = lastImage; this.whole = whole; this.accept = accept; this.zero = zero; this.comment = comment;
		}
		static ConsumptionDraft from(SpotConsumptionEvent event) {
			return event == null ? new ConsumptionDraft(0, 0, true, false, false, "")
					: new ConsumptionDraft(event.firstImage, Math.max(0, event.lastImage), event.lastImage == -1, event.acceptEarlierUnknown,
							event.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP, event.comment);
		}
		boolean matches(ConsumptionDraft other) { return image == other.image && lastImage == other.lastImage && whole == other.whole && accept == other.accept && zero == other.zero && comment.equals(other.comment); }
	}

	private ConsumptionDraft consumptionForm() {
		return new ConsumptionDraft(((Number) consumptionImage.getValue()).intValue(), ((Number) consumptionLastImage.getValue()).intValue(),
				consumptionWholeRecording.isSelected(), acceptEarlierUnknown.isSelected(), assignEarlierZero.isSelected(), consumptionComment.getText());
	}

	private boolean consumptionFieldsDirty() {
		if (loadingConsumption || referenceSpot == null || current == null) return false;
		Input input = selectedInput(referenceSpot);
		SpotConsumptionEvent event = pendingEvents.containsKey(referenceSpot) ? pendingEvents.get(referenceSpot) : input == null ? null : input.consumptionEvent;
		return !consumptionForm().matches(ConsumptionDraft.from(event));
	}

	private void stashConsumption(String name) {
		if (name == null || loadingConsumption) return;
		if (consumptionFieldsDirty()) consumptionDrafts.put(name, consumptionForm());
		else consumptionDrafts.remove(name);
	}

	private void loadConsumption(String name) {
		Input input = selectedInput(name);
		SpotConsumptionEvent event = pendingEvents.containsKey(name) ? pendingEvents.get(name) : input == null ? null : input.consumptionEvent;
		ConsumptionDraft draft = consumptionDrafts.containsKey(name) ? consumptionDrafts.get(name) : ConsumptionDraft.from(event);
		loadingConsumption = true;
		try { consumptionImage.setValue(draft.image); consumptionLastImage.setValue(draft.lastImage); consumptionWholeRecording.setSelected(draft.whole);
			acceptEarlierUnknown.setSelected(draft.accept); assignEarlierZero.setSelected(draft.zero); consumptionComment.setText(draft.comment); }
		finally { loadingConsumption = false; }
		updateConsumptionTime();
	}

	private SpotConsumptionEvent consumptionObservation() {
		boolean none = referenceSituation.getSelectedItem() == ReferenceSituation.NO_CONSUMPTION;
		if (none && consumptionWholeRecording.isSelected()) return SpotConsumptionEvent.noConsumptionEntireRecording(consumptionComment.getText());
		if (current == null || current.target.experiment == null) throw new IllegalStateException("Open the experiment camera sequence to identify the original image and acquisition time.");
		Experiment exp = current.target.experiment;
		int image = ((Number) consumptionImage.getValue()).intValue();
		double[] times = SpotAcquisitionTimeline.camera(exp, exp.getAnalysisFrameCount());
		if (image >= times.length) throw new IllegalArgumentException("Camera image T=" + image + " is outside this recording.");
		if (exp.getSeqCamData() == null) throw new IllegalStateException("Open the experiment camera sequence first.");
		String file = exp.getSeqCamData().getFileNameFromImageList(image);
		if (file == null || file.isEmpty()) throw new IllegalStateException("The original camera image cannot be identified.");
		if (none) {
			int end = ((Number) consumptionLastImage.getValue()).intValue();
			if (end >= times.length) throw new IllegalArgumentException("Last camera image is outside this recording.");
			return new SpotConsumptionEvent(SpotConsumptionEvent.Kind.NO_CONSUMPTION, image, Paths.get(file).getFileName().toString(), times[image],
					end, times[end], false, consumptionComment.getText());
		}
		if (assignEarlierZero.isSelected()) return new SpotConsumptionEvent(SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
				image, Paths.get(file).getFileName().toString(), times[image], -1, Double.POSITIVE_INFINITY, false, consumptionComment.getText());
		return new SpotConsumptionEvent(image, Paths.get(file).getFileName().toString(), times[image],
				acceptEarlierUnknown.isSelected(), consumptionComment.getText());
	}

	private void updateConsumptionTime() {
		try { SpotConsumptionEvent event = consumptionObservation(); consumptionTime.setText(event.entireRecording() ? "All timestamps in this recording" : "Elapsed time: " + event.timeSeconds
				+ (event.lastImage >= 0 ? "–" + event.lastTimeSeconds : "") + " s | " + event.imageName); }
		catch (RuntimeException ex) { consumptionTime.setText(ex.getMessage()); }
	}

	private void useCurrentConsumptionImage() {
		try {
			Experiment exp = current == null ? null : current.target.experiment;
			if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null
					|| exp.getSeqCamData().getSequence().getFirstViewer() == null) throw new IllegalStateException("Open the camera viewer and select the first fully consumed image.");
			consumptionImage.setValue(exp.getSeqCamData().getSequence().getFirstViewer().getPositionT());
			updateConsumptionTime();
		} catch (RuntimeException ex) { error(ex); }
	}

	private void validateConsumption() {
		try { applyConsumption(consumptionObservation()); } catch (RuntimeException ex) { error(ex); }
	}

	void applyConsumption(SpotConsumptionEvent event) {
		Input input = selectedInput(selectedSpotName());
		if (input == null || current == null || busy) return;
		Reference ref = decision(input.name);
		if (input.preconsumed) throw new IllegalArgumentException("Clear the fully-consumed-before-first-image tag in Define spots before declaring a later event.");
		if (ref != null && ref.kind == ReferenceKind.FAILED_DEPOSIT) throw new IllegalArgumentException("This spot is excluded as a failed deposit. Resolve that reference decision before declaring consumption.");
		pendingEvents.put(input.name, Objects.requireNonNull(event));
		consumptionDrafts.remove(input.name);
		loadConsumption(input.name);
		recalculateStaged("Observation validated: " + event.describe() + ". Save on Load/save to retain it for all methods.");
	}

	private void removeConsumption() {
		String name = selectedSpotName();
		if (selectedInput(name) == null || busy) return;
		pendingEvents.put(name, null);
		consumptionDrafts.remove(name);
		loadConsumption(name);
		recalculateStaged("Consumption observation removed from the working calculation. Save to remove it from SpotsDescription.csv.");
	}

	private void resetConsumption() {
		consumptionDrafts.remove(selectedSpotName());
		loadConsumption(selectedSpotName());
		refreshActionStates();
	}

	private static ReferenceSituation situationFor(Row row) {
		if (row == null) return ReferenceSituation.INITIAL;
		if (row.fullyConsumed) return ReferenceSituation.FULLY_CONSUMED;
		if (row.input.consumptionEvent != null) return row.input.consumptionEvent.kind == SpotConsumptionEvent.Kind.NO_CONSUMPTION
				? ReferenceSituation.NO_CONSUMPTION : ReferenceSituation.CONSUMED_LATER;
		if (row.excluded) return ReferenceSituation.FAILED;
		if (row.input.preconsumed || row.reference != null && row.reference.kind == ReferenceKind.PRECONSUMED)
			return ReferenceSituation.PRECONSUMED;
		if (row.reference != null && row.reference.kind == ReferenceKind.DELAYED) return ReferenceSituation.HIDDEN;
		if (row.reference != null && row.reference.kind != ReferenceKind.INITIAL) return ReferenceSituation.OTHER;
		return ReferenceSituation.INITIAL;
	}

	private void updateReferenceGuidance() {
		ReferenceSituation situation = (ReferenceSituation) referenceSituation.getSelectedItem();
		if (situation == null) return;
		boolean donor = situation == ReferenceSituation.PRECONSUMED, failed = situation == ReferenceSituation.FAILED;
		boolean none = situation == ReferenceSituation.NO_CONSUMPTION;
		boolean later = situation == ReferenceSituation.CONSUMED_LATER || none;
		consumptionFields.setVisible(later);
		consumptionWholeRecording.setVisible(none);
		consumptionRangeRow.setVisible(none && !consumptionWholeRecording.isSelected());
		consumptionFirstLabel.setText(none ? "First camera image (viewer T, starts at 0)" : "First fully consumed camera image (viewer T, starts at 0)");
		consumptionImage.setVisible(!none || !consumptionWholeRecording.isSelected());
		consumptionFirstLabel.setVisible(!none || !consumptionWholeRecording.isSelected());
		acceptEarlierUnknown.setVisible(!none);
		assignEarlierZero.setVisible(!none);
		consumptionExplanation.setText(none ? "Declare no consumption over the whole recording or a selected inclusive image interval: consumed = 0, remaining = 1. For filtered images with initial-reference estimation, hmax is the median of valid observations in this scope. One declaration per spot: validating replaces its previous declaration."
				: "Identify the first image showing full consumption. From that image onward: consumed = 1. Choose whether to keep earlier fractions (unavailable values stay unknown), accept unknown values, or explicitly assign consumed = 0 before this image.");
		boolean full = situation == ReferenceSituation.FULLY_CONSUMED || selectedRow() != null && selectedRow().fullyConsumed;
		approveButton.setVisible(!donor && !failed && !full && !later);
		inspectReferenceButton.setVisible(!donor && !failed && !full && !later);
		borrowButton.setVisible(situation == ReferenceSituation.HIDDEN || situation == ReferenceSituation.OTHER);
		preconsumedButton.setVisible(donor && !full);
		excludeButton.setVisible(failed && !full);
		borrowButton.setVisible(!full && (situation == ReferenceSituation.HIDDEN || situation == ReferenceSituation.OTHER));
		switch (situation) {
		case NO_CONSUMPTION: referenceAdvice.setText("Confirm by inspecting the recording. Only the declared scope is assigned zero consumption. Filtered images also estimate hmax from at least three valid observations in this scope when using initial-reference estimation."); break;
		case CONSUMED_LATER: referenceAdvice.setText("To obtain a 0-to-1 step curve, select Assign consumed = 0 before this image, then Validate consumption observation. This explicitly assigns the earlier interval and resolves review without hmax."); break;
		case INITIAL: referenceAdvice.setText("Check the proposed measurement, then approve. Choose another observation if it does not represent the intact deposit."); break;
		case HIDDEN: referenceAdvice.setText("Check the first clear view, or estimate from other spots. A delayed reference cannot recover earlier consumption."); break;
		case PRECONSUMED: referenceAdvice.setText("For partial consumption, estimate a reference from comparable donors. This is different from the fully-consumed-before-first-image tag."); break;
		case FULLY_CONSUMED: referenceAdvice.setText("The user tag fixes consumed = 1 at every timestamp, independently of occlusions. Set or clear this spot-level tag in Define spots; no hmax or donors are needed."); break;
		case FAILED: referenceAdvice.setText("Exclude only a failed deposit. It will be omitted from aggregates, not counted as fully consumed. Confirm with Exclude failed deposit."); break;
		default: referenceAdvice.setText("Choose a valid observation on the chart, or enter a positive value, time and justification below. Approve to use it."); break;
		}
		Row row = selectedRow();
		if (none) referenceProposal.setText("The chosen scope is assigned consumed = 0 and remaining = 1. Filtered-image initial-reference estimation uses the valid-observation median in this scope as hmax when available.");
		else if (later) referenceProposal.setText("No hmax is required for a validated step assignment or an accepted unknown beginning.");
		else if (row == null && decision(selectedSpotName()) != null && decision(selectedSpotName()).kind == ReferenceKind.FULLY_CONSUMED)
			referenceProposal.setText("Fully consumed by user declaration. No hmax required; no individual curve is invented when the method has no recorded timeline.");
		else if (row == null) referenceProposal.setText("Select an experiment and Preview calculation to inspect its spots.");
		else if (row.fullyConsumed) referenceProposal.setText("No reference required. Fully consumed is an explicit user-assigned outcome, not a measured zero.");
		else if (!referenceValue.getText().trim().isEmpty()) {
			double[] times = row.input.result.getTimesSeconds();
			int sample = -1;
			try { sample = Arrays.binarySearch(times, Double.parseDouble(referenceTime.getText())); } catch (NumberFormatException ignored) { }
			referenceProposal.setText("Value " + referenceValue.getText() + " " + row.input.result.getQuantity(row.key.quantity).getUnit()
					+ " at " + referenceTime.getText() + " seconds" + (sample >= 0 ? " (sample " + (sample + 1) + ")" : "")
					+ ". Source: " + referenceSource.getText());
		} else referenceProposal.setText("No positive initial reference is available. Inspect the observations or choose the situation that explains the missing deposit.");
		revalidate();
	}

	private void refreshGaps(Row row) {
		DefaultTableModel model = (DefaultTableModel) gaps.getModel();
		model.setRowCount(0);
		for (Object[] gap : FractionGapReview.rows(row)) model.addRow(gap);
		gapStatus.setText(row == null ? "Preview calculation to inspect gaps." : row.input.consumptionEvent != null && row.input.consumptionEvent.entireRecording()
				? "User verified no consumption throughout the recording; declared consumed = 0 at all timestamps. Gap filling is not needed."
				: row.input.consumptionEvent != null && row.input.consumptionEvent.kind == SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP
				? "User assigned consumed = 0 before the selected image, then 1. Gap filling is not needed."
				: row.fullyConsumed ? "User-declared consumed fraction is 1 at all timestamps; gap filling is not needed." : row.fractions == null
				? "Resolve the initial reference and preview to inspect gaps." : model.getRowCount() + " gaps. Endpoint values use measurement units, before normalization.");
	}

	private void inspectReference() {
		if (selectedRow() == null) return;
		chartReturnStep = Step.REFERENCE;
		rawMeasurements.setSelected(true);
		updateChart();
		refreshActionStates();
		chartsTabs.setSelectedIndex(0);
		mainTabs.setSelectedIndex(1);
		status.setText("Click a valid positive original observation, then Open Find hmax to approve it.");
	}

	private void showSelectedGap() {
		Row row = selectedRow();
		if (row == null || row.fractions == null || gaps.getSelectedRow() < 0) return;
		int index = gaps.convertRowIndexToModel(gaps.getSelectedRow());
		plugins.fmp.multitools.experiment.spot.measurement.SpotDerivedSeries.Gap gap = row.fractions.getGaps().get(index);
		chartReturnStep = Step.OCCLUSION;
		updateChart();
		double[] times = row.input.result.getTimesSeconds();
		double left = times[Math.max(0, gap.firstMissing - 1)] / 60;
		double right = times[Math.min(times.length - 1, gap.lastMissing + 1)] / 60;
		org.jfree.chart.plot.IntervalMarker marker = new org.jfree.chart.plot.IntervalMarker(left, right);
		marker.setPaint(new java.awt.Color(245, 185, 70)); marker.setAlpha(.25f);
		individualChart.getChart().getXYPlot().addDomainMarker(marker, org.jfree.chart.ui.Layer.BACKGROUND);
		double padding = Math.max((right - left) * .25, 1.0 / 60);
		individualChart.getChart().getXYPlot().getDomainAxis().setRange(left - padding, right + padding);
		chartsTabs.setSelectedIndex(0); mainTabs.setSelectedIndex(1);
		status.setText("Highlighted the selected gap and its brackets. Return to calculation step to adjust the general rules.");
	}

	private void openIssue(Step destination) {
		int index = issues.getSelectedRow();
		if (index < 0 || current == null)
			return;
		String name = String.valueOf(issueModel.getValueAt(issues.convertRowIndexToModel(index), 0));
		String reason = String.valueOf(issueModel.getValueAt(issues.convertRowIndexToModel(index), 1));
		selectSpotByName(name);
		if (rowByName(name) == null) { reviewSelectedSpot(); return; }
		showStep(FractionSession.occlusionIssue(reason) && destination == Step.OCCLUSION ? Step.OCCLUSION
				: destination);
		mainTabs.setSelectedIndex(0);
		reviewTask.setText("Needs review — " + name + ": " + reason + "\n"
				+ (destination == Step.REFERENCE ? "Inspect and justify the initial reference below." : "Inspect the gap rules and advanced correction diagnostics below, then preview any changes."));
	}

	private void reviewSelectedIssue() {
		int index = issues.getSelectedRow();
		if (index >= 0) {
			String reason = String.valueOf(issueModel.getValueAt(issues.convertRowIndexToModel(index), 1));
			openIssue(FractionSession.occlusionIssue(reason) ? Step.OCCLUSION : Step.REFERENCE);
		}
	}

	private void selectSpotByName(String name) {
		if (current == null || name == null)
			return;
		for (int i = 0; i < spotModel.getRowCount(); i++)
			if (name.equals(spotModel.getValueAt(i, 0))) {
				boolean was = updating;
				updating = true;
				int viewRow = spots.convertRowIndexToView(i);
				spots.clearSelection();
				spotPicker.setSelectedItem(name);
				if (viewRow >= 0) {
					spots.setRowSelectionInterval(viewRow, viewRow);
					spots.scrollRectToVisible(spots.getCellRect(viewRow, 0, true));
				}
				updating = was;
				selectionChanged();
				return;
			}
	}

	private void locateSpot() {
		presentSelectedSpot();
	}

	/** Keep the experiment, cage, and spot charts on the measure chosen in this panel. */
	private void showSelectedMeasureOnCharts() {
		if (parent == null)
			return;
		SpotMeasurementMethod chosenMethod = (SpotMeasurementMethod) method.getSelectedItem();
		String chosenQuantity = (String) quantity.getSelectedItem();
		if (chosenMethod == null || chosenQuantity == null)
			return;
		if (parent.dlgMeasure != null && parent.dlgMeasure.chartsPanel != null)
			parent.dlgMeasure.chartsPanel.selectMeasure(chosenMethod, chosenQuantity);
		if (parent.dlgMeasureColor != null && parent.dlgMeasureColor.chartsColorPanel != null)
			parent.dlgMeasureColor.chartsColorPanel.selectMeasure(chosenMethod, chosenQuantity);
		if (parent.dlgKymos != null && parent.dlgKymos.tabKymoGraph != null)
			parent.dlgKymos.tabKymoGraph.selectMeasure(chosenMethod, chosenQuantity);
	}

	/** Open the acquisition chart for this method in selected-spot mode and zoom the camera onto that ROI. */
	private void presentSelectedSpot() {
		if (suppressSpotPresentation || busy || parent == null || current == null)
			return;
		String name = selectedSpotName();
		if (name == null)
			return;
		spotChartFollowsSelection = true;
		Experiment exp = current.target.experiment;
		if (exp == null || exp.getSpots() == null) {
			status.setText("Open an experiment to show this spot.");
			return;
		}
		Spot spot = exp.getSpots().findSpotByName(name);
		if (spot == null) {
			status.setText(name + " is not on the open experiment, so the camera cannot zoom to it.");
			return;
		}
		SpotMeasurementMethod method = current.selection.method;
		if (method == null)
			return;
		String quantity = current.selection.quantity;
		Row row = selectedRow();
		if (row != null && row.input.result != null && row.input.result.getMethod() == method
				&& spot.getMethodMeasurements().get(method) == null)
			spot.getMethodMeasurements().put(row.input.result);
		boolean shown = false;
		switch (method) {
		case FILTER:
			if (parent.dlgMeasure != null && parent.dlgMeasure.chartsPanel != null) {
				parent.dlgMeasure.chartsPanel.showSpot(exp, method, quantity, spot);
				shown = true;
			}
			break;
		case COLOR:
			if (parent.dlgMeasureColor != null && parent.dlgMeasureColor.chartsColorPanel != null) {
				parent.dlgMeasureColor.chartsColorPanel.showSpot(exp, method, quantity, spot);
				shown = true;
			}
			break;
		default:
			if (parent.dlgKymos != null && parent.dlgKymos.tabKymoGraph != null) {
				parent.dlgKymos.tabKymoGraph.showSpot(exp, method, quantity, spot);
				shown = true;
			}
			break;
		}
		if (!shown) {
			SpotChartRoiFocus.moveViewerToSpotTAndSelectRoi(exp.getSeqCamData(), spot);
			if (parent.dlgSpots != null)
				parent.dlgSpots.onMeasureChartSpotClicked(spot);
		}
		if (exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null
				|| exp.getSeqCamData().getSequence().getFirstViewer() == null)
			status.setText("Measurement chart opened. Open the experiment camera viewer to zoom on this spot.");
	}

	private Key activeSettingsKey() {
		Key key = current != null ? current.selection : selection();
		Row row = selectedRow();
		if (spotOverride.isSelected() && row != null)
			return key.forSpot(row.input.name);
		return key.forSpot("");
	}

	private void retargetSettings(Key newKey) {
		if (newKey == null)
			return;
		if (controlsKey != null && !controlsKey.equals(newKey)) {
			capturePending(controlsKey);
			Settings next = pendingSettings.containsKey(newKey) ? pendingSettings.get(newKey)
					: current != null ? current.plan.settingsFor(newKey) : formBaseline;
			readControls(next);
		}
		controlsKey = newKey;
		refreshActionStates();
	}

	private void capturePending(Key key) {
		if (key == null || current == null)
			return;
		try {
			Settings edited = controls();
			if (!FractionSession.sameSettings(edited, current.plan.settingsFor(key)))
				pendingSettings.put(key, edited);
			else
				pendingSettings.remove(key);
		} catch (RuntimeException ex) {
			pendingSettings.put(key, formBaseline);
		}
	}

	private boolean isUnsaved() {
		if (!pendingEvents.isEmpty() || !consumptionDrafts.isEmpty() || consumptionFieldsDirty()) return true;
		try {
			if (current == null) {
				if (!FractionSession.sameSettings(controls(), formBaseline))
					return true;
			} else if (controlsKey != null && !FractionSession.sameSettings(controls(), current.plan.settingsFor(controlsKey)))
				return true;
		} catch (RuntimeException ex) {
			return true;
		}
		if (!pendingSettings.isEmpty() || !referenceDrafts.isEmpty())
			return true;
		Row row = selectedRow();
		if (row != null && !new Draft(referenceValue.getText(), referenceTime.getText(), referenceSource.getText()).matches(row))
			return true;
		if (current == null)
			return false;
		if (savedPlan == null)
			return true;
		return !FractionSession.sameSlice(current.plan, savedPlan, current.selection);
	}

	/** Experiment browsing saves automatically. Unvalidated drafts and failed writes keep the old selection. */
	boolean saveBeforeExperimentChange(Key key, Target target) {
		stashReference(referenceSpot);
		stashConsumption(referenceSpot);
		if (!isUnsaved()) return true;
		try {
			if (!referenceDrafts.isEmpty()) throw new IllegalStateException("Approve or reset the reference fields for "
					+ String.join(", ", referenceDrafts.keySet()) + " before changing experiment.");
			if (!consumptionDrafts.isEmpty()) throw new IllegalStateException("Validate or reset the consumption observation for "
					+ String.join(", ", consumptionDrafts.keySet()) + " before changing experiment.");
			saveNow(key, target);
			return true;
		} catch (Exception ex) {
			error(ex);
			String message = "The experiment was not changed. Your edits are still in the fraction workspace.\n" + ex.getMessage();
			status.setText(message);
			if (!synchronousForTest) JOptionPane.showMessageDialog(this, message, "Fraction changes could not be saved", JOptionPane.WARNING_MESSAGE);
			return false;
		}
	}

	private boolean resolveUnsaved(String action, Key key, Target target, boolean reloadOnDiscard) {
		if (!isUnsaved())
			return true;
		UnsavedChoice choice = unsavedChoiceForTest;
		unsavedChoiceForTest = null;
		if (choice == null)
			choice = prompt(action);
		if (choice == UnsavedChoice.CANCEL)
			return false;
		if (choice == UnsavedChoice.DISCARD) {
			try {
				discardUnsaved(reloadOnDiscard);
				return true;
			} catch (Exception ex) {
				error(ex);
				return false;
			}
		}
		try {
			saveNow(key, target);
			return true;
		} catch (Exception ex) {
			error(ex);
			status.setText("Save failed; edits are still in this workspace. " + ex.getMessage());
			return false;
		}
	}

	private UnsavedChoice prompt(String action) {
		int choice = JOptionPane.showOptionDialog(this,
				action + " would discard unsaved fraction settings or reference decisions.\n"
						+ "Save writes SpotFractionSettings.xml and any edited consumption observations in SpotsDescription.csv. Primary measurements are not modified.",
				"Unsaved fraction changes", JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null,
				new Object[] { "Save", "Discard", "Cancel" }, "Save");
		if (choice == 0)
			return UnsavedChoice.SAVE;
		if (choice == 1)
			return UnsavedChoice.DISCARD;
		return UnsavedChoice.CANCEL;
	}

	private void discardUnsaved(boolean reloadSavedCalculation) throws Exception {
		pendingEvents.clear();
		consumptionDrafts.clear();
		pendingSettings.clear();
		referenceDrafts.clear();
		pendingChartPick = null;
		if (reloadSavedCalculation && savedPlan != null && current != null) {
			SpotFractionPlan file = SpotFractionStore.read(current.target.measures);
			SpotFractionPlan plan = file.copy();
			List<Input> restoredInputs = inputs(current.target, current.selection.method, current.selection.quantity, true);
			List<Row> rows = SpotFractionCalculator.calculate(restoredInputs, current.selection, plan);
			savedPlan = file;
			loadConsumption(null);
			show(new State(current.target, current.selection, plan, restoredInputs, rows));
			readControls(current.plan.settingsFor(controlsKey == null ? current.selection : controlsKey));
			status.setText("Discarded unsaved changes and restored the last loaded calculation.");
			refreshActionStates();
			return;
		}
		current = null;
		savedPlan = null;
		clearRows();
		readControls(formBaseline);
		controlsKey = selection();
		status.setText("Discarded unsaved changes.");
		refreshActionStates();
		refreshInputStatus();
	}

	private void clearForNewSelection(boolean reloadQuantities) {
		pendingEvents.clear();
		consumptionDrafts.clear();
		current = null;
		savedPlan = null;
		pendingSettings.clear();
		referenceDrafts.clear();
		referenceSpot = null;
		pendingChartPick = null;
		clearRows();
		if (reloadQuantities)
			setQuantities();
		Settings loaded = Settings.DEFAULT;
		try {
			Target target = targetForSelection();
			loaded = SpotFractionStore.read(target.measures).settingsFor(selection());
		} catch (Exception ex) {
			status.setText("Saved fraction settings could not be shown: " + ex.getMessage());
		}
		formBaseline = loaded;
		readControls(loaded);
		controlsKey = selection();
		refreshInputStatus();
		refreshActionStates();
	}

	private void refreshInputStatus() {
		try {
			SpotMeasurementMethod selected = (SpotMeasurementMethod) method.getSelectedItem();
			Target target = targetForSelection();
			Path file = target.measures.resolve(selected.fileName());
			boolean available = java.nio.file.Files.exists(file);
			String binNote = selected.isKymographDerived()
					? "Vertical measurements use the selected kymograph bin."
					: "This method is read from the results directory and does not follow kymograph bin selection.";
			boolean loaded = current != null && current.selection.equals(selection()) && !current.rows.isEmpty();
			inputStatus.setText((available ? "Primary file available" : loaded ? "Observations in memory; primary file absent" : "Primary file missing")
					+ " | " + file.getFileName() + " | " + (selected.isKymographDerived() ? "Selected vertical bin" : "Experiment results"));
			inputStatus.setToolTipText(file + " | " + binNote);
		} catch (RuntimeException ex) {
			inputStatus.setText(
					"No experiment selected. This workspace reads existing primary files and does not acquire images or rewrite them.");
		}
	}

	private void refreshActionStates() {
		if (refreshing)
			return;
		refreshing = true;
		try {
			boolean experimentReady = parent != null && parent.expListComboLazy.getSelectedIndex() >= 0 || testTarget != null;
			boolean rowReady = selectedRow() != null;
			Input selectedInput = selectedInput(selectedSpotName());
			boolean eventEditable = !busy && selectedInput != null && !selectedInput.preconsumed
					&& (decision(selectedSpotName()) == null || decision(selectedSpotName()).kind != ReferenceKind.FAILED_DEPOSIT);
			setAction(validateConsumptionButton, eventEditable, "Apply the selected user observation to its stated scope. Save is separate. This replaces the spot's previous consumption declaration.", "Select a spot that is not tagged fully consumed at the start or excluded.");
			setAction(removeConsumptionButton, !busy && selectedInput != null && selectedInput.consumptionEvent != null,
					"Remove the declared full-consumption boundary. Save to persist the removal.", "No consumption observation is assigned to this spot.");
			setAction(resetConsumptionButton, !busy && selectedInput != null,
					"Discard unvalidated field edits and restore the working observation.", "Select a spot first.");
			setAction(currentImageButton, eventEditable && current.target.experiment != null, "Copy camera viewer T, starting at zero.", "Open the experiment camera viewer first.");
			boolean pending = reviewable(selectedSpotName());
			Reference selectedDecision = decision(selectedSpotName());
			boolean exempt = selectedDecision != null && (selectedDecision.kind == ReferenceKind.FULLY_CONSUMED || selectedDecision.kind == ReferenceKind.FAILED_DEPOSIT);
			setAction(resetReferenceButton, !busy && current != null && (resetReferenceScope.getSelectedIndex() == 1
					|| selectedInput != null && !selectedInput.preconsumed),
					"Clear references and reviewed flags in this scope for the current method and quantity, then recalculate. Failed-deposit reference exclusions in scope are cleared too.",
					"Preview calculation first. Fully-consumed-before-first-image tags are edited in Define spots.");
			boolean draft = rowReady && !new Draft(referenceValue.getText(), referenceTime.getText(), referenceSource.getText()).matches(selectedRow());
			setAction(markReviewedButton, !busy && hasLocalSpot(selectedSpotName() == null ? "" : selectedSpotName()) && !exempt
					&& (selectedInput == null || selectedInput.consumptionEvent == null)
					&& (selectedDecision == null || !selectedDecision.reviewedByUser) && !draft,
					"Record that you examined the current reference without changing its status. An estimate remains estimated; undefined references still require a decision.",
					"Select an unreviewed reference. Approve typed reference edits first; fully consumed and excluded spots are already user decisions.");
			editReferenceFields.setEnabled(!busy && !exempt);
			setAction(reviewSpotButton, !busy && pending, "Open the relevant step for this spot's unresolved decision.",
					"Select a spot marked Needs review. Ready and excluded spots do not require a decision.");
			setAction(nextSpotButton, !busy && firstUnresolved(selectedSpotName()) != null,
					"Open the next unresolved spot in this experiment. Current drafts stay pending; nothing is automatically approved.",
					"There are no other unresolved spots in this experiment / method / quantity.");
			setAction(reviewIssueButton, !busy && issues.getSelectedRow() >= 0, "Open the relevant step for the selected issue.", "Select an unresolved issue first.");
			setAction(inspectReferenceButton, !busy && rowReady, "Show original observations, including before a reference is approved.", "Preview and select a spot first.");
			setAction(showGapButton, !busy && rowReady && gaps.getSelectedRow() >= 0,
					"Highlight this gap and its brackets on the individual chart.", "Select a gap from the last preview first.");
			setAction(returnToStepButton, !busy, "Return to the reference or occlusion panel without changing the calculation.", "Wait for the current calculation.");
			setAction(previewButton, !busy && experimentReady,
					"Apply the settings and reference decisions shown here to the working calculation. Does not write a file.",
					"Choose an experiment. This workspace does not acquire images.");
			setAction(saveButton, !busy && experimentReady && isUnsaved(),
					"Write fraction settings and references, plus edited consumption observations in SpotsDescription.csv. Primary files are unchanged.",
					isUnsaved() ? "Choose an experiment before saving." : "There are no unsaved fraction settings or references.");
			setAction(restoreButton, !busy && experimentReady,
					"Load SpotFractionSettings.xml into the working calculation.",
					"Choose an experiment before restoring saved settings.");
			setAction(approveButton, !busy && rowReady && !exempt,
					"Validate the reference fields into the working calculation. A delayed approval does not recover earlier consumption.",
					"Select a spot in a preview before approving a reference.");
			setAction(borrowButton, !busy && rowReady && !exempt,
					"Use the median of approved initial references from the same cage. Donor names are stored. Failed deposits are not donors.",
					"Select a spot in a preview before borrowing a reference.");
			setAction(preconsumedButton, !busy && rowReady && !exempt,
					"The first clear view is already partly consumed. Estimate hmax from comparable approved donors in the same cage, stimulus and concentration.",
					"Select a spot in a preview before marking it pre-consumed.");
			setAction(excludeButton, !busy && rowReady && !exempt,
					"Mark a failed deposit. The spot is omitted from aggregates and is not converted into apparent consumption.",
					"Select a spot in a preview before excluding a failed deposit.");
			boolean override = rowReady && current != null && current.plan.settings.containsKey(selectedRow().key);
			setAction(removeOverrideButton, !busy && override,
					"Delete the selected spot's settings override. It then inherits the experiment settings.",
					"This spot has no settings override to remove.");
			setAction(locateButton, !busy && rowReady && parent != null,
					"Show this spot in the camera viewer when that viewer is open.",
					rowReady ? "Open the experiment camera viewer before locating a spot." : "Select a spot before locating it.");
			setAction(openReferenceButton, pendingChartPick != null,
					"Go to Find hmax. A chart click fills the reference from the original measurement, not from the plotted fraction.",
					"Click a valid positive observation on the individual chart first.");
			setAction(batchButton, !busy && experimentReady,
					"Write the current experiment-level settings to each experiment in the range. References are not copied.",
					"Choose an experiment range before applying settings.");
			setAction(reviewListButton, !busy && experimentReady,
					"Read pending items from saved calculation files in the range. Images and primary series stay unloaded.",
					"Choose an experiment range before reading saved review items.");
			setAction(openReviewButton, !busy && reviews.getSelectedRow() >= 0,
					"Load the experiment, method, quantity and spot named by this saved item.",
					"Select a saved review item first.");
			backButton.setVisible(step != Step.OVERVIEW);
			if (!busy) {
				view.setEnabled(!rawMeasurements.isSelected());
				connectSimilar.setEnabled(!rawMeasurements.isSelected());
				syncTolerance();
				syncBaselineControls();
			}
			if (!isUnsaved()) {
				unsaved.setText("No unsaved changes");
				unsaved.setToolTipText("Working settings and references match the last file loaded or saved for this selection.");
			} else if (current != null && controlsDiffer()) {
				unsaved.setText("Unsaved changes - preview to update results");
				unsaved.setToolTipText(
						"The controls differ from the displayed calculation. Preview applies them in memory. Save writes the file.");
			} else {
				unsaved.setText("Unsaved changes");
				unsaved.setToolTipText(
						"Reference decisions or settings are in memory only. Save writes SpotFractionSettings.xml.");
			}
		} finally {
			refreshing = false;
		}
	}

	private boolean controlsDiffer() {
		try {
			return controlsKey != null && current != null
					&& !FractionSession.sameSettings(controls(), current.plan.settingsFor(controlsKey));
		} catch (RuntimeException ex) {
			return true;
		}
	}

	/** Table, chart and viewer updates have to run on the Swing thread. Preview computes off that thread. */
	private void runOnEdt(Runnable action) {
		if (SwingUtilities.isEventDispatchThread()) {
			action.run();
			return;
		}
		try {
			SwingUtilities.invokeAndWait(action);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while updating the fraction workspace", ex);
		} catch (java.lang.reflect.InvocationTargetException ex) {
			Throwable cause = ex.getCause() == null ? ex : ex.getCause();
			if (cause instanceof RuntimeException)
				throw (RuntimeException) cause;
			if (cause instanceof Error)
				throw (Error) cause;
			throw new IllegalStateException(cause);
		}
	}

	private static void setAction(JButton button, boolean enabled, String enabledTip, String disabledTip) {
		button.setEnabled(enabled);
		button.setToolTipText(enabled ? enabledTip : disabledTip);
	}

	private abstract class Task {
		abstract State execute() throws Exception;

		abstract void complete(State state);

	}

	private void run(Task task, boolean stoppable) {
		if (busy)
			return;
		busy = true;
		cancelRequested = false;
		stop.setEnabled(stoppable);
		Map<JComponent, Boolean> enabled = new IdentityHashMap<>();
		for (JComponent component : editors()) {
			enabled.put(component, component.isEnabled());
			component.setEnabled(false);
		}
		boolean comboEnabled = parent != null && parent.expListComboLazy.isEnabled();
		if (parent != null)
			parent.expListComboLazy.setEnabled(false);
		refreshActionStates();
		status.setText("Calculating from saved measurements...");
		Runnable finish = () -> {
			busy = false;
			if (parent != null)
				parent.expListComboLazy.setEnabled(comboEnabled);
			stop.setEnabled(false);
			cancelRequested = false;
			enabled.forEach(JComponent::setEnabled);
			refreshActionStates();
		};
		if (synchronousForTest) {
			try {
				task.complete(task.execute());
			} catch (Exception ex) {
				error(ex);
			} finally {
				finish.run();
			}
			return;
		}
		new SwingWorker<State, Void>() {
			@Override
			protected State doInBackground() throws Exception {
				return task.execute();
			}

			@Override
			protected void done() {
				try {
					task.complete(get());
				} catch (InterruptedException ex) {
					Thread.currentThread().interrupt();
					error(ex);
				} catch (ExecutionException ex) {
					error(ex.getCause() == null ? ex : ex.getCause());
				} finally {
					finish.run();
				}
			}
		}.execute();
	}

	private List<JComponent> editors() {
		return Arrays.asList(method, quantity, spotPicker, similar, changing, tail, toleranceMode, illumination,
				referenceEstimation, tolerance, maximumGap, median, baselineStart, baselineEnd, first, last, spotOverride,
				referenceValue, referenceTime, referenceSource, spots, reviews, issues, aggregateGroup, aggregateMeasure,
				showAdvancedReference, showAdvancedOcclusion, referenceSituation, editReferenceFields, resetReferenceScope, gaps, rawMeasurements, spotFilter,
				consumptionImage, consumptionLastImage, consumptionWholeRecording, acceptEarlierUnknown, assignEarlierZero, consumptionComment);
	}

	private void clearRows() {
		refreshGaps(null);
		referenceProposal.setText("Preview calculation to inspect a reference.");
		boolean was = updating;
		updating = true;
		spotModel.setRowCount(0);
		filterSpotRows();
		reviewTask.setVisible(false);
		issueModel.setRowCount(0);
		spotPicker.removeAllItems();
		aggregateGroup.removeAllItems();
		updating = was;
		individualChart.setChart(null);
		aggregateChart.setChart(null);
		if (fractionCharts != null) fractionCharts.refreshChart();
		diagnosticsChart.setChart(null);
		referenceStatus.setText(" ");
		spotStatus.setText("No spot selected");
		context.setText("No calculation is in memory for this selection.");
	}

	private void error(Throwable error) {
		String message = error.getMessage() == null ? error.toString() : error.getMessage();
		status.setText("Cannot update fractions: " + message);
		if (fractionCharts != null) fractionCharts.reportError("Cannot display fractions: " + message);
		report.append(error.toString() + "\n");
	}

	private JButton button(String label, Runnable action) {
		JButton created = new JButton(label);
		created.addActionListener(e -> action.run());
		actionButtons.add(created);
		return created;
	}

	private static JPanel row(Component... components) {
		JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 2)) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
		};
		panel.setAlignmentX(Component.LEFT_ALIGNMENT);
		for (Component component : components)
			panel.add(component);
		return panel;
	}

	private static JPanel column(Component... components) {
		JPanel panel = new JPanel() {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
		};
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		panel.setAlignmentX(Component.LEFT_ALIGNMENT);
		for (Component component : components)
			panel.add(component);
		return panel;
	}

	private static JPanel section(String title, Component... components) {
		JPanel panel = column(components);
		panel.setBorder(BorderFactory.createTitledBorder(title));
		return panel;
	}

	private static JPanel disclosure(String title, String text) {
		JCheckBox toggle = new JCheckBox(title);
		JTextArea details = note(text);
		details.setVisible(false);
		JPanel panel = column(toggle, details);
		toggle.addActionListener(e -> { details.setVisible(toggle.isSelected()); panel.revalidate(); });
		return panel;
	}

	private static JScrollPane scroll(Component component) {
		JScrollPane pane = new JScrollPane(component);
		pane.setBorder(null);
		pane.getVerticalScrollBar().setUnitIncrement(16);
		return pane;
	}

	private static JTextArea note(int rows) {
		JTextArea area = note("");
		area.setRows(rows);
		return area;
	}

	private static JTextArea note(String text) {
		JTextArea area = new JTextArea(text) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
		};
		area.setEditable(false);
		area.setOpaque(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setColumns(56);
		area.setRows(Math.min(5, Math.max(2, text.isEmpty() ? 2 : (text.length() / 110) + 1)));
		area.setBorder(null);
		area.setAlignmentX(Component.LEFT_ALIGNMENT);
		return area;
	}

	private static DefaultTableModel tableModel(String... names) {
		return new DefaultTableModel(names, 0) {
			private static final long serialVersionUID = 1L;

			@Override
			public boolean isCellEditable(int row, int column) {
				return false;
			}
		};
	}

	private static DefaultListCellRenderer renderer() {
		return new DefaultListCellRenderer() {
			private static final long serialVersionUID = 1L;

			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected,
					boolean focus) {
				return super.getListCellRendererComponent(list, label(value), index, selected, focus);
			}
		};
	}

	static String label(Object value) {
		if (value == SpotMeasurementMethod.FILTER)
			return "Image filters";
		if (value == SpotMeasurementMethod.COLOR)
			return "Color distance";
		if (value == SpotMeasurementMethod.VERTICAL_LINE)
			return "Vertical line";
		if (value == SpotMeasurementMethod.X_LINES)
			return "X lines";
		if (value == SpotMeasurementMethod.RIM_LINES)
			return "Rim lines";
		if (value == GapPolicy.NONE || value == TailPolicy.KEEP_MISSING)
			return "Keep missing (NaN)";
		if (value == GapPolicy.HOLD_PREVIOUS || value == TailPolicy.HOLD_PREVIOUS)
			return "Hold previous";
		if (value == GapPolicy.LINEAR)
			return "Linear interpolation";
		if (value == TailPolicy.REVIEW)
			return "Request review";
		if (value == Tolerance.PERCENT_REFERENCE)
			return "% of reference";
		if (value == Tolerance.ABSOLUTE)
			return "Measurement units";
		if (value == Tolerance.ROBUST_NOISE)
			return "Estimated noise (3 sigma)";
		if (value == Illumination.NONE)
			return "Off";
		if (value == Illumination.CAGE)
			return "Per cage";
		if (value == Illumination.EXPERIMENT)
			return "Whole experiment";
		if (value == ReferenceKind.INITIAL)
			return "Initial";
		if (value == ReferenceKind.DELAYED)
			return "Delayed";
		if (value == ReferenceKind.EXPLICIT)
			return "External";
		if (value == ReferenceKind.BORROWED)
			return "Borrowed";
		if (value == ReferenceKind.PRECONSUMED)
			return "Pre-consumed";
		if (value == ReferenceKind.FAILED_DEPOSIT)
			return "Excluded";
		if (value == ReferenceKind.OBSERVED_MAXIMUM)
			return "Maximum observation";
		if (value == ReferenceKind.BASELINE_MEDIAN)
			return "Baseline median";
		if (value == ReferenceKind.AUTOMATIC_MEDIAN)
			return "Automatic median (editable)";
		if ("color_integral".equals(value))
			return "Color integral (vertical line)";
		if (value instanceof ReferenceEstimation || value instanceof Group)
			return String.valueOf(value);
		if (value == null)
			return "";
		return String.valueOf(value).toLowerCase(Locale.ROOT).replace('_', ' ');
	}

	private static final class Draft {
		final String value;
		final String time;
		final String source;

		Draft(String value, String time, String source) {
			this.value = value == null ? "" : value;
			this.time = time == null ? "" : time;
			this.source = source == null ? "" : source;
		}

		boolean matches(Row row) {
			Reference ref = row.reference;
			if (ref == null || !Double.isFinite(ref.value) || ref.kind == ReferenceKind.FAILED_DEPOSIT)
				return value.trim().isEmpty() && (time.trim().isEmpty() || "0".equals(time.trim()) || "0.0".equals(time.trim()) || "NaN".equals(time.trim()))
						&& (ref == null ? source.trim().isEmpty() : source.equals(ref.source));
			return value.trim().equals(Double.toString(ref.value)) && time.trim().equals(Double.toString(ref.timeSeconds))
					&& source.equals(ref.source);
		}
	}
}
