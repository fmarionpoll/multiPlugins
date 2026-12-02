package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JTabbedPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

import org.jfree.data.xy.XYSeriesCollection;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import plugins.fmp.multiSPOTS.dlg.fractions._DlgCalculateFractions_.Step;
import plugins.fmp.multiSPOTS.dlg.fractions._DlgCalculateFractions_.Target;
import plugins.fmp.multiSPOTS.dlg.fractions._DlgCalculateFractions_.UnsavedChoice;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Input;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionCalculator.Row;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Illumination;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Key;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Reference;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceEstimation;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceKind;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Review;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Settings;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.Tolerance;
import plugins.fmp.multitools.experiment.spot.fraction.SpotFractionStore;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasuredQuantity;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementCsv;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMeasurementMethod;
import plugins.fmp.multitools.experiment.spot.measurement.SpotMethodResult;
import plugins.fmp.multitools.experiment.spot.measurement.SpotProcessingSettings.GapPolicy;
import plugins.fmp.multitools.experiment.spot.measurement.SpotProcessingSettings.TailPolicy;
import plugins.fmp.multitools.experiment.spot.measurement.SpotSampleFlags;

public class CalculateSpotFractionsPanelTest {
	@Test public void experimentFractionChartsUseCameraCagePositionsAndKeepGroupsInsideEachCage() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			icy.preferences.IcyPreferences.init();
			plugins.fmp.multitools.experiment.Experiment exp = new plugins.fmp.multitools.experiment.Experiment();
			int[] physicalOrder = {7, 2, 9, 1, 5, 4};
			java.util.Map<Integer, List<org.jfree.chart.ChartPanel>> charts = new java.util.TreeMap<>();
			for (int i = 0; i < physicalOrder.length; i++) {
				int id = physicalOrder[i];
				plugins.fmp.multitools.experiment.cage.Cage cage = new plugins.fmp.multitools.experiment.cage.Cage();
				plugins.kernel.roi.roi2d.ROI2DRectangle roi = new plugins.kernel.roi.roi2d.ROI2DRectangle(
						new java.awt.geom.Point2D.Double(i % 3 * 200, i / 3 * 200),
						new java.awt.geom.Point2D.Double(i % 3 * 200 + 100, i / 3 * 200 + 100));
				roi.setName("cage" + id); cage.setCageRoi(roi); cage.getProperties().setCageID(id); exp.getCages().cagesList.add(cage);
				charts.put(id, Collections.singletonList(new org.jfree.chart.ChartPanel(null)));
			}
			javax.swing.JPanel plots = new javax.swing.JPanel(); java.awt.Dimension size = new java.awt.Dimension(300, 200);
			FractionChartsPanel.placeCharts(plots, exp, charts, size, true);
			java.awt.GridLayout grid = (java.awt.GridLayout) plots.getLayout();
			assertEquals(2, grid.getRows()); assertEquals(3, grid.getColumns());
			for (int i = 0; i < physicalOrder.length; i++) assertSame(charts.get(physicalOrder[i]).get(0), plots.getComponent(i));
			charts.remove(5); // No data must leave a hole instead of moving the last cage.
			FractionChartsPanel.placeCharts(plots, exp, charts, size, true);
			assertEquals(6, plots.getComponentCount()); assertFalse(plots.getComponent(4) instanceof org.jfree.chart.ChartPanel);
			assertSame(charts.get(4).get(0), plots.getComponent(5));
			charts.put(7, Arrays.asList(new org.jfree.chart.ChartPanel(null), new org.jfree.chart.ChartPanel(null)));
			FractionChartsPanel.placeCharts(plots, exp, charts, size, true);
			Container groups = (Container) plots.getComponent(0); assertEquals(2, groups.getComponentCount());
			assertSame(charts.get(7).get(0), groups.getComponent(0)); assertSame(charts.get(7).get(1), groups.getComponent(1));
			assertSame(charts.get(2).get(0), plots.getComponent(1));
		});
	}
	@Test public void referenceResetCanTargetOneSpotOrAllSpotsAndSaveTheNewCalculation() throws Exception {
		Path root = folder.newFolder("reset-references").toPath();
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		Key other = new Key(SpotMeasurementMethod.COLOR, "grey_signal", "A");
		SpotFractionPlan stored = new SpotFractionPlan();
		stored.references.put(other, new Reference(ReferenceKind.EXPLICIT, 90, 0, "Other method", true, "other", Collections.emptyList()));
		SpotFractionStore.write(root, stored);
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 50}),
					spot("B", 1, false, new double[] {100, 75}), spot("C", 1, true, new double[] {100, 40}),
					spot("D", 1, false, new double[] {100, 40}), spot("E", 1, false, new double[] {0, 0})));
			click(panel, "Preview calculation"); panel.spotFilter.setSelectedItem("All spots");
			panel.spotPicker.setSelectedItem("A"); panel.referenceValue.setText("200"); panel.referenceSource.setText("External reference");
			click(panel, "Approve reference"); assertEquals(ReferenceKind.EXPLICIT, panel.testingRow("A").reference.kind);
			panel.spotPicker.setSelectedItem("B"); click(panel, "Approve reference");
			panel.spotPicker.setSelectedItem("E"); click(panel, "Mark reviewed");
			panel.spotPicker.setSelectedItem("D");
			panel.applyConsumption(plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.noConsumptionEntireRecording("Verified unchanged"));
			panel.spotPicker.setSelectedItem("A"); panel.resetReferenceScope.setSelectedIndex(0);
			click(panel, "Reset reference decisions");
			assertEquals(ReferenceKind.INITIAL, panel.testingRow("A").reference.kind);
			assertEquals(100, panel.testingRow("A").reference.value, 0); assertFalse(panel.testingRow("A").reviewedByUser);
			assertTrue(panel.testingRow("B").reviewedByUser); assertTrue(panel.testingRow("E").reviewedByUser);
			panel.referenceSource.setText("Unapproved draft");
			panel.resetReferenceScope.setSelectedIndex(1); click(panel, "Reset reference decisions");
			assertFalse(panel.testingRow("A").reviewedByUser); assertFalse(panel.testingRow("B").reviewedByUser);
			assertFalse(panel.testingRow("E").reviewedByUser); assertFalse(panel.testingRow("E").issues.isEmpty());
			assertFalse(panel.referenceSource.getText().equals("Unapproved draft"));
			assertTrue(panel.testingRow("C").fullyConsumed); assertTrue(panel.testingRow("C").reviewedByUser);
			assertTrue(panel.testingRow("D").input.consumptionEvent.entireRecording());
			assertArrayEquals(new double[2], panel.testingRow("D").consumed(), 0);
			assertEquals(90, panel.testingPlan().references.get(other).value, 0);
			click(panel, "Save fraction settings and references"); assertFalse(panel.testingUnsaved());
			click(panel, "Restore saved fraction settings and references");
			assertFalse(panel.testingRow("A").reviewedByUser); assertFalse(panel.testingRow("B").reviewedByUser);
			assertTrue(panel.testingRow("D").input.consumptionEvent.entireRecording());
		});
		assertEquals(90, SpotFractionStore.read(root).references.get(other).value, 0);
	}
	@Test public void experimentChangesAutoSaveAndUnchangedPreviewsDoNotRewriteTheFile() throws Exception {
		Path root = folder.newFolder("experiment-autosave").toPath();
		SwingUtilities.invokeAndWait(() -> {
			try {
				List<Input> sources = inputs(spot("A", 1, false, new double[] {100, 50}));
				_DlgCalculateFractions_ panel = workspace(root, "", sources);
				assertTrue(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
				assertFalse(Files.exists(root.resolve(SpotFractionStore.FILENAME)));
				click(panel, "Preview calculation"); click(panel, "Approve reference");
				panel.tolerance.setValue(12.0);
				panel.unsavedChoiceForTest = UnsavedChoice.CANCEL; // Autosave must not request or consume a prompt answer.
				assertTrue(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
				assertEquals(UnsavedChoice.CANCEL, panel.unsavedChoiceForTest);
				assertFalse(panel.testingUnsaved());
				SpotFractionPlan saved = SpotFractionStore.read(root);
				assertTrue(saved.references.get(KEY.forSpot("A")).reviewedByUser);
				assertEquals(12, saved.settingsFor(KEY).tolerance, 0);
				Path file = root.resolve(SpotFractionStore.FILENAME);
				java.nio.file.attribute.FileTime marker = java.nio.file.attribute.FileTime.fromMillis(123456000);
				Files.setLastModifiedTime(file, marker);
				java.nio.file.attribute.FileTime before = Files.getLastModifiedTime(file);
				_DlgCalculateFractions_ reopened = workspace(root, "", sources);
				reopened.tolerance.setValue(12.0); // Match the saved controls loaded by experiment selection.
				click(reopened, "Preview calculation");
				assertFalse(reopened.testingUnsaved());
				assertTrue(reopened.saveBeforeExperimentChange(KEY, reopened.target(0, KEY.method)));
				assertEquals(before, Files.getLastModifiedTime(file));
			} catch (Exception ex) { throw new RuntimeException(ex); }
		});
	}

	@Test public void experimentAutosaveKeepsUnvalidatedDraftsAndPersistsValidatedObservations() throws Exception {
		Path root = folder.newFolder("experiment-autosave-drafts").toPath();
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 50})));
			click(panel, "Preview calculation");
			panel.referenceSource.setText("Draft reference justification");
			assertFalse(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
			assertEquals("Draft reference justification", panel.referenceSource.getText());
			assertFalse(Files.exists(root.resolve(SpotFractionStore.FILENAME)));
			click(panel, "Approve reference");
			assertTrue(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.CONSUMED_LATER);
			panel.consumptionComment.setText("Unvalidated observation");
			assertFalse(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
			assertEquals("Unvalidated observation", panel.consumptionComment.getText());
			panel.applyConsumption(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 1, true, "Validated observation"));
			assertTrue(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
			assertFalse(panel.testingUnsaved());
		});
		assertEquals("Validated observation", plugins.fmp.multitools.experiment.spots.SpotConsumptionEventsCsv.read(root.resolve("SpotsDescription.csv")).get("A").comment);
	}

	@Test public void failedExperimentAutosaveKeepsTheWorkingDecisions() throws Exception {
		Path root = folder.newFolder("experiment-autosave-failure").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 50})));
			click(panel, "Preview calculation"); click(panel, "Approve reference");
			Properties broken = new Properties(); broken.setProperty("version", "999");
			try (java.io.OutputStream out = Files.newOutputStream(root.resolve(SpotFractionStore.FILENAME))) {
				broken.storeToXML(out, "Newer unsupported file");
			} catch (java.io.IOException ex) { throw new RuntimeException(ex); }
			assertFalse(panel.saveBeforeExperimentChange(KEY, panel.target(0, KEY.method)));
			assertTrue(panel.testingUnsaved()); assertTrue(panel.testingRow("A").reviewedByUser);
			assertEquals(100, panel.testingRow("A").reference.value, 0);
		});
	}

	@Test public void fractionCagesUseStimulusColorsAndRawGreyFlyTracesWithDeduplicatedLegends() {
		Spot a = spot("A", 1, false, new double[] {100, 999, 50}, 0, SpotSampleFlags.OCCLUDED, 0);
		Spot b = spot("B", 1, false, new double[] {100, 75, 50});
		Spot c = spot("C", 1, false, new double[] {100, 80, 60});
		a.getProperties().setStimulus("sucrose"); a.getProperties().setColor(java.awt.Color.RED);
		b.getProperties().setStimulus("sucrose"); b.getProperties().setColor(java.awt.Color.RED);
		c.getProperties().setStimulus("yeast"); c.getProperties().setColor(java.awt.Color.BLUE);
		a.getMethodMeasurements().put(new SpotMethodResult(KEY.method, new double[] {0, 60, 120}, new double[] {0, .4, Double.NaN},
				"covered_fraction", Collections.emptyMap(), Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity",
						new double[] {100, 999, 50}, new int[] {0, SpotSampleFlags.OCCLUDED, 0}))));
		List<Input> inputs = inputs(a, b, c); SpotFractionPlan plan = new SpotFractionPlan();
		List<Row> rows = SpotFractionCalculator.calculate(inputs, KEY, plan);
		org.jfree.chart.plot.XYPlot plot = SpotFractionChart.createCage(rows, SpotFractionChart.View.FRACTION_CONSUMED, false).getXYPlot();
		for (int i = 0; i < 6; i++) assertEquals(i < 4 ? java.awt.Color.RED : java.awt.Color.BLUE, plot.getRenderer().getSeriesPaint(i));
		assertEquals(2, plot.getLegendItems().getItemCount());
		assertEquals("sucrose", plot.getLegendItems().get(0).getLabel()); assertEquals("yeast", plot.getLegendItems().get(1).getLabel());
		assertEquals(3, plot.getDataset(1).getSeriesCount());
		assertEquals(.4, plot.getDataset(1).getYValue(0, 1), 0); assertNull(plot.getDataset(1).getY(0, 2));
		assertEquals(1, plot.getDataset(1).getXValue(0, 1), 0);
		assertEquals("Fly presence (covered fraction)", plot.getRangeAxis(1).getLabel());
		assertSame(plot.getRangeAxis(1), plot.getRangeAxisForDataset(1));
		assertEquals(java.awt.Color.LIGHT_GRAY, plot.getRenderer(1).getSeriesPaint(0));
		assertArrayEquals(new float[] {3, 3}, ((java.awt.BasicStroke) plot.getRenderer(1).getSeriesStroke(0)).getDashArray(), 0);
		assertNull(SpotFractionChart.createCage(rows, SpotFractionChart.View.FRACTION_CONSUMED, false, false).getXYPlot().getDataset(1));
		assertEquals(java.awt.Color.RED, new Input(inputs.get(0), null).color);
		plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Group group =
				plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.build(inputs, rows, KEY, plan).get(0);
		org.jfree.chart.plot.CombinedDomainXYPlot aggregate = (org.jfree.chart.plot.CombinedDomainXYPlot) SpotFractionAggregateChart.create(group,
				plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Measure.SUM_CONSUMED, rows, true).getPlot();
		org.jfree.chart.plot.XYPlot totals = (org.jfree.chart.plot.XYPlot) aggregate.getSubplots().get(0);
		assertEquals(java.awt.Color.RED, totals.getRenderer().getSeriesPaint(0));
		assertEquals(java.awt.Color.RED, totals.getRenderer().getSeriesPaint(1));
		assertEquals(2, totals.getDataset(1).getSeriesCount());
	}
	@Test public void sectionTabsChartDirectlyWithoutOpeningWorkspaceAndShareSelectionAndAggregates() throws Exception {
		Path root = folder.newFolder("fraction-section-charts").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 50}),
					spot("B", 1, false, new double[] {100, 75}), spot("C", 4, false, new double[] {100, 20})));
			JTabbedPane tabs = panel.buildSectionTabs();
			assertEquals(3, tabs.getTabCount()); assertEquals("Calculate fractions", tabs.getTitleAt(0));
			assertEquals("Charts", tabs.getTitleAt(1)); assertEquals("Load/save", tabs.getTitleAt(2));
			FractionChartsPanel charts = (FractionChartsPanel) tabs.getComponentAt(1);
			javax.swing.JList<String> modes = new javax.swing.JList<>();
			assertEquals(java.awt.Color.GRAY, charts.mode.getRenderer().getListCellRendererComponent(modes, "Aggregated fractions", 1, false, false).getForeground());
			assertFalse(java.awt.Color.GRAY.equals(charts.mode.getRenderer().getListCellRendererComponent(modes, "Individual fractions", 0, false, false).getForeground()));
			find(charts, "Display chart").doClick(); // Calculates without opening the editing workspace.
			assertNotNull(charts.chart.getChart());
			assertTrue(charts.chart.getChart().getTitle().getText().startsWith("A"));
			JComboBox<?> spot = findComboWithModel(charts, charts.spot.getModel());
			assertNotNull(spot); spot.setSelectedItem("B");
			assertEquals("B", panel.spotPicker.getSelectedItem());
			assertTrue(charts.chart.getChart().getTitle().getText().startsWith("B"));
			panel.rawMeasurements.setSelected(true); charts.refreshChart();
			assertTrue(charts.chart.getChart().getXYPlot().getRangeAxis().getLabel().startsWith("Fraction"));
			charts.mode.setSelectedIndex(1);
			assertFalse(charts.chart.getChart().getPlot() instanceof org.jfree.chart.plot.CombinedDomainXYPlot);
			assertFalse(findComboWithModel(charts, charts.mode.getModel()).getParent().isVisible());
			charts.scope.setSelectedIndex(0);
			assertEquals(2, charts.plots.getComponentCount());
			assertFalse(charts.chart.getChart().getPlot() instanceof org.jfree.chart.plot.CombinedDomainXYPlot);
			org.jfree.chart.ChartPanel firstCage = (org.jfree.chart.ChartPanel) charts.plots.getComponent(0);
			org.jfree.chart.ChartPanel secondCage = (org.jfree.chart.ChartPanel) charts.plots.getComponent(1);
			assertEquals(firstCage.getChart().getXYPlot().getDomainAxis().getRange(), secondCage.getChart().getXYPlot().getDomainAxis().getRange());
			assertEquals(firstCage.getChart().getXYPlot().getRangeAxis().getRange(), secondCage.getChart().getXYPlot().getRangeAxis().getRange());
			assertEquals(2, panel.aggregateGroup.getItemCount());
			assertTrue(findComboWithModel(charts, charts.mode.getModel()).getParent().isVisible());
			charts.scope.setSelectedIndex(1); charts.cage.setSelectedItem(1);
			assertEquals(1, charts.plots.getComponentCount());
			panel.aggregateMeasure.setSelectedItem(plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Measure.SUM_CONSUMED);
			assertEquals(.75, charts.chart.getChart().getXYPlot().getDataset().getYValue(0, 1), 0);
			charts.mode.setSelectedIndex(0);
			assertEquals(4, charts.chart.getChart().getXYPlot().getDataset().getSeriesCount());
			charts.cage.setSelectedItem(4);
			assertEquals(2, charts.chart.getChart().getXYPlot().getDataset().getSeriesCount());
			assertTrue(charts.chart.getChart().getTitle().getText().contains("4"));
			charts.scope.setSelectedIndex(0);
			assertEquals(2, charts.plots.getComponentCount());
			for (Component component : charts.plots.getComponents()) assertNull(((org.jfree.chart.ChartPanel) component).getChart().getXYPlot().getDataset(1));
			charts.flies.doClick();
			for (Component component : charts.plots.getComponents()) assertNotNull(((org.jfree.chart.ChartPanel) component).getChart().getXYPlot().getDataset(1));
			charts.flies.doClick();
			for (Component component : charts.plots.getComponents()) assertNull(((org.jfree.chart.ChartPanel) component).getChart().getXYPlot().getDataset(1));
			charts.scope.setSelectedIndex(2);
			assertEquals(1, charts.plots.getComponentCount());
			assertEquals("B", charts.spot.getSelectedItem());
			charts.cage.setSelectedItem(4);
			assertEquals("C", panel.spotPicker.getSelectedItem());
			assertEquals(1, charts.spot.getItemCount());
			assertTrue(charts.chart.getChart().getTitle().getText().startsWith("C"));
			find(charts, "Refresh").doClick(); assertNotNull(charts.chart.getChart());
			panel.unsavedChoiceForTest = UnsavedChoice.DISCARD;
			panel.method.setSelectedItem(SpotMeasurementMethod.VERTICAL_LINE);
			assertNull(charts.chart.getChart());
			assertNotNull(findComboWithModel(charts, panel.quantity.getModel()));
		});
	}

	private static JComboBox<?> findComboWithModel(Container root, javax.swing.ComboBoxModel<?> model) {
		for (Component child : root.getComponents()) {
			if (child instanceof JComboBox && ((JComboBox<?>) child).getModel() == model) return (JComboBox<?>) child;
			if (child instanceof Container) { JComboBox<?> found = findComboWithModel((Container) child, model); if (found != null) return found; }
		}
		return null;
	}
	@Test public void consumptionStepSurvivesNavigationSaveReloadAndRemovalAndDrawsAVerticalBoundary() throws Exception {
		Path root = folder.newFolder("consumption-step").toPath();
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {999, 999, 999}, 1, 1, 1),
					spot("B", 1, false, new double[] {100, 80, 60})));
			click(panel, "Preview calculation"); panel.spotFilter.setSelectedItem("All spots"); panel.spotPicker.setSelectedItem("A");
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.CONSUMED_LATER);
			panel.acceptEarlierUnknown.doClick(); panel.assignEarlierZero.doClick();
			assertFalse(panel.acceptEarlierUnknown.isSelected());
			panel.spotPicker.setSelectedItem("B"); panel.spotPicker.setSelectedItem("A");
			assertTrue(panel.assignEarlierZero.isSelected());
			panel.acceptEarlierUnknown.doClick(); assertFalse(panel.assignEarlierZero.isSelected());
			panel.assignEarlierZero.doClick();
			panel.applyConsumption(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(
					plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.FULLY_CONSUMED_STEP,
					26, "frame26.jpg", 1.5, -1, Double.POSITIVE_INFINITY, false, "Assign step"));
			Row row = panel.testingRow("A");
			assertArrayEquals(new double[] {0, 0, 1}, row.consumed(), 0); assertTrue(row.issues.isEmpty());
			for (SpotFractionChart.View view : SpotFractionChart.fractionViews()) {
				XYSeriesCollection data = SpotFractionChart.data(row, view, false);
				double before = view == SpotFractionChart.View.FRACTION_CONSUMED ? 0 : 1;
				assertEquals(1.5 / 60, data.getXValue(1, 2), 0);
				assertEquals(1.5 / 60, data.getXValue(1, 3), 0);
				assertEquals(before, data.getYValue(1, 2), 0); assertEquals(1 - before, data.getYValue(1, 3), 0);
				org.jfree.chart.JFreeChart chart = SpotFractionChart.create(row, view, false);
				assertTrue(chart.getXYPlot().getRenderer().getToolTipGenerator(1, 4).generateToolTip(data, 1, 4).contains("User assigned consumption step"));
			}
			click(panel, "Save fraction settings and references"); assertFalse(panel.testingUnsaved());
			click(panel, "Restore saved fraction settings and references");
			assertTrue(panel.assignEarlierZero.isSelected()); assertArrayEquals(new double[] {0, 0, 1}, panel.testingRow("A").consumed(), 0);
			click(panel, "Remove consumption observation");
			assertTrue(Double.isNaN(panel.testingRow("A").consumed()[0])); assertFalse(panel.testingRow("A").issues.isEmpty());
			click(panel, "Save fraction settings and references");
		});
		assertTrue(plugins.fmp.multitools.experiment.spots.SpotConsumptionEventsCsv.read(root.resolve("SpotsDescription.csv")).isEmpty());
	}
	@Test public void noConsumptionWholeRecordingCanBeValidatedSavedAndRemovedWithoutACameraOrHmax() throws Exception {
		Path root = folder.newFolder("no-consumption").toPath();
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {999, 999}, 1, 1)));
			click(panel, "Preview calculation");
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.NO_CONSUMPTION);
			panel.consumptionComment.setText("Reviewed whole recording");
			click(panel, "Validate consumption observation");
			assertArrayEquals(new double[2], panel.testingRow("A").consumed(), 0);
			assertEquals(0, panel.spots.getRowCount()); assertTrue(panel.testingRow("A").reviewedByUser);
			assertNull(panel.testingRow("A").reference);
			click(panel, "Save fraction settings and references"); assertFalse(panel.testingUnsaved());
			click(panel, "Restore saved fraction settings and references");
			assertTrue(panel.testingRow("A").input.consumptionEvent.entireRecording());
			assertEquals("Reviewed whole recording", panel.consumptionComment.getText());
			click(panel, "Remove consumption observation");
			assertTrue(Double.isNaN(panel.testingRow("A").consumed()[0]));
			assertFalse(panel.testingRow("A").issues.isEmpty());
		});
		assertTrue(plugins.fmp.multitools.experiment.spots.SpotConsumptionEventsCsv.read(root.resolve("SpotsDescription.csv")).get("A").entireRecording());
	}
	@Test public void noConsumptionIntervalScopeAndFieldsSurviveNavigationAndReload() throws Exception {
		Path root = folder.newFolder("no-consumption-range").toPath();
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 60, 30}), spot("B", 1, false, new double[] {100, 80, 50})));
			click(panel, "Preview calculation"); panel.spotFilter.setSelectedItem("All spots"); panel.spotPicker.setSelectedItem("A");
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.NO_CONSUMPTION);
			panel.applyConsumption(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(
					plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent.Kind.NO_CONSUMPTION, 1, "first.jpg", 1, 1, 1, false, "One frame"));
			assertArrayEquals(new double[] {0, 0, .7}, panel.testingRow("A").consumed(), 1e-12);
			click(panel, "Save fraction settings and references");
			panel.spotPicker.setSelectedItem("B"); panel.spotPicker.setSelectedItem("A");
			assertFalse(panel.consumptionWholeRecording.isSelected()); assertEquals(1, panel.consumptionLastImage.getValue());
			click(panel, "Restore saved fraction settings and references");
			assertArrayEquals(new double[] {0, 0, .7}, panel.testingRow("A").consumed(), 1e-12);
		});
	}
	@Test public void consumptionObservationPreviewsSavesReloadsAndCanBeRemovedWithoutEditingPrimaryData() throws Exception {
		Path root = folder.newFolder("consumption-event").toPath();
		byte[] primary = primary(root, SpotMeasurementMethod.FILTER, 100, 80);
		Files.write(root.resolve("SpotsDescription.csv"), "#;version;2.0\n".getBytes(java.nio.charset.Charset.defaultCharset()));
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20", inputs(spot("A", 1, false,
					new double[] {999, 999, 999}, 1, 1, 1)));
			click(panel, "Preview calculation");
			assertEquals(1, panel.spots.getRowCount());
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.CONSUMED_LATER);
			panel.applyConsumption(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 1, true, "First fully consumed frame"));
			assertArrayEquals(new double[] {Double.NaN, 1, 1}, panel.testingRow("A").consumed(), 0);
			assertTrue(panel.testingRow("A").reviewedByUser);
			assertEquals(0, panel.spots.getRowCount());
			assertTrue(panel.testingUnsaved());
			click(panel, "Save fraction settings and references");
			assertFalse(panel.testingUnsaved());
			click(panel, "Restore saved fraction settings and references");
			assertArrayEquals(new double[] {Double.NaN, 1, 1}, panel.testingRow("A").consumed(), 0);
			assertEquals(26, panel.consumptionImage.getValue());
			click(panel, "Remove consumption observation");
			assertNull(panel.testingRow("A").input.consumptionEvent);
			assertFalse(panel.testingRow("A").issues.isEmpty());
			click(panel, "Save fraction settings and references");
		});
		assertTrue(plugins.fmp.multitools.experiment.spots.SpotConsumptionEventsCsv.read(root.resolve("SpotsDescription.csv")).isEmpty());
		assertArrayEquals(primary, Files.readAllBytes(root.resolve(SpotMeasurementMethod.FILTER.fileName())));
		assertFalse(Files.exists(root.resolve("SpotsFractionMeasurements.csv")));
	}

	@Test public void consumptionDraftSurvivesNavigationAndDiscardDoesNotPersistAValidatedObservation() throws Exception {
		Path root = folder.newFolder("consumption-draft").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 80}),
					spot("B", 1, false, new double[] {100, 70})));
			click(panel, "Preview calculation");
			panel.spotFilter.setSelectedItem("All spots");
			panel.spotPicker.setSelectedItem("A");
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.CONSUMED_LATER);
			panel.consumptionImage.setValue(26); panel.consumptionComment.setText("Inspect this frame");
			panel.spotPicker.setSelectedItem("B"); panel.spotPicker.setSelectedItem("A");
			assertEquals(26, panel.consumptionImage.getValue());
			assertEquals("Inspect this frame", panel.consumptionComment.getText());
			panel.applyConsumption(new plugins.fmp.multitools.experiment.spot.SpotConsumptionEvent(26, "frame26.jpg", 1, true, "Checked"));
			panel.unsavedChoiceForTest = _DlgCalculateFractions_.UnsavedChoice.DISCARD;
			click(panel, "Restore saved fraction settings and references");
			assertNull(panel.testingRow("A").input.consumptionEvent);
			assertArrayEquals(new double[] {0, .2}, panel.testingRow("A").consumed(), 1e-12);
		});
		assertFalse(Files.exists(root.resolve("SpotsDescription.csv")));
	}
	private static final Key KEY = new Key(SpotMeasurementMethod.FILTER, "signal", "");
	@Rule
	public TemporaryFolder folder = new TemporaryFolder();

	private static Spot spot(String name, int cage, boolean consumed, double[] values, int... flags) {
		Spot spot = new Spot();
		spot.getProperties().setName(name);
		spot.getProperties().setCageID(cage);
		spot.setConsumedBeforeRecording(consumed);
		double[] times = new double[values.length];
		double[] fly = new double[values.length];
		for (int i = 0; i < times.length; i++) {
			times[i] = i;
			fly[i] = flags.length > 0 && flags[i] != 0 ? 1 : 0;
		}
		int[] sampleFlags = flags.length == 0 ? new int[values.length] : flags;
		spot.getMethodMeasurements().put(new SpotMethodResult(KEY.method, times, fly, "fraction", Collections.emptyMap(),
				Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity", values, sampleFlags))));
		return spot;
	}

	private static List<Input> inputs(Spot... spots) {
		List<Input> inputs = new java.util.ArrayList<>();
		for (Spot spot : spots)
			inputs.add(new Input(spot, KEY.method));
		return inputs;
	}

	@Test
	public void workspaceUsesThreeStepsChartsAndExplicitSaveLabels() throws Exception {
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
			assertEquals(0, ((javax.swing.DefaultComboBoxModel<String>) panel.quantity.getModel()).getIndexOf("thresholded_signal"));
			assertEquals(1, ((javax.swing.DefaultComboBoxModel<String>) panel.quantity.getModel()).getIndexOf("fly_pixel_excluded_signal"));
			Set<String> buttons = new HashSet<>();
			Set<String> tabs = new HashSet<>();
			StringBuilder copy = new StringBuilder();
			collect(panel, buttons, tabs, copy);
			assertTrue(buttons.containsAll(Arrays.asList("Preview calculation", "Restore saved fraction settings and references",
					"Save fraction settings and references", "1. Find hmax - initial reference", "2. Handle occlusions",
					"3. Review fractions", "Back to the three steps", "Apply & save range", "Saved review list",
					"Stop after current experiment", "Approve reference", "Borrow initial reference", "Exclude failed deposit")));
			assertFalse(buttons.contains("Load saved"));
			assertFalse(buttons.contains("Preview current"));
			assertFalse(buttons.contains("Calculate & save current"));
			assertTrue(tabs.containsAll(Arrays.asList("Calculate fractions", "Charts", "Load/save", "Individual fractions",
					"Aggregated fractions", "Correction diagnostics")));
			assertTrue(copy.toString().contains("SpotsFractionMeasurements.csv"));
			assertTrue(copy.toString().contains("not in this workspace yet"));
			assertEquals(Illumination.NONE, panel.controls().illumination);
			assertEquals(TailPolicy.KEEP_MISSING, panel.controls().tail);
			assertFalse(panel.spotOverride.isSelected());
			assertEquals(Tolerance.PERCENT_REFERENCE, panel.controls().toleranceMode);
			panel.method.setSelectedItem(SpotMeasurementMethod.VERTICAL_LINE);
			assertEquals(2, ((javax.swing.DefaultComboBoxModel<String>) panel.quantity.getModel()).getIndexOf("color_integral"));
			assertEquals(ReferenceEstimation.INITIAL_OBSERVATION, panel.controls().referenceEstimation);
			assertFalse(panel.baselineStart.isEnabled());
			panel.toleranceMode.setSelectedItem(Tolerance.ROBUST_NOISE);
			assertFalse(panel.tolerance.isEnabled());
			assertTrue(panel.tolerance.getToolTipText().toLowerCase(java.util.Locale.ROOT).contains("disabled"));
			panel.referenceEstimation.setSelectedItem(ReferenceEstimation.BASELINE_MEDIAN);
			assertTrue(panel.baselineStart.isEnabled());
			panel.baselineStart.setValue(5.0);
			panel.baselineEnd.setValue(15.0);
			assertEquals(300, panel.controls().baselineStartSeconds, 0);
			assertEquals(900, panel.controls().baselineEndSeconds, 0);
			panel.referenceEstimation.setSelectedItem(ReferenceEstimation.INTACT_RECORDING_MEDIAN);
			assertEquals(ReferenceEstimation.INTACT_RECORDING_MEDIAN, panel.controls().referenceEstimation);
			assertFalse(panel.baselineStart.isEnabled());
			assertFalse(panel.baselineEnd.isEnabled());
			assertEquals(2, panel.view.getItemCount());
			assertEquals(SpotFractionChart.View.FRACTION_REMAINING, panel.view.getItemAt(0));
			assertEquals(SpotFractionChart.View.FRACTION_CONSUMED, panel.view.getItemAt(1));
			assertEquals(2, panel.diagnosticView.getItemCount());
			assertEquals(4, panel.aggregateMeasure.getItemCount());
			panel.showStep(Step.OCCLUSION);
			panel.mainTabs.setSelectedIndex(1);
			panel.mainTabs.setSelectedIndex(0);
			panel.showStep(Step.REFERENCE);
			assertEquals(Step.REFERENCE, panel.testingStep());
			panel.showStep(Step.OVERVIEW);
			assertEquals(Step.OVERVIEW, panel.testingStep());
		});
	}

	@Test
	public void navigationKeepsTheSpotDraftAndDoesNotReloadDisk() throws Exception {
		Path root = folder.newFolder("nav").toPath();
		byte[] primary = primary(root, SpotMeasurementMethod.FILTER, 100, 80);
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_09", inputs(spot("A", 1, false, new double[] { 100, 80 }),
					spot("B", 1, false, new double[] { 100, 70 })));
			click(panel, "Preview calculation");
			assertEquals("A", panel.spotPicker.getSelectedItem());
			panel.referenceValue.setText("123");
			panel.showStep(Step.OCCLUSION);
			panel.mainTabs.setSelectedIndex(1);
			panel.mainTabs.setSelectedIndex(2);
			panel.mainTabs.setSelectedIndex(0);
			panel.showStep(Step.REFERENCE);
			assertEquals("123", panel.referenceValue.getText());
			assertEquals(100, panel.testingPlan().references.get(KEY.forSpot("A")).value, 0);
			assertEquals("A", panel.spotPicker.getSelectedItem());
			panel.spotPicker.setSelectedItem("B");
			panel.spotPicker.setSelectedItem("A");
			assertEquals("123", panel.referenceValue.getText());
			assertEquals(SpotMeasurementMethod.FILTER, panel.method.getSelectedItem());
			assertTrue(panel.testingUnsaved());
		});
		assertArrayEquals(primary, Files.readAllBytes(root.resolve(SpotMeasurementMethod.FILTER.fileName())));
	}

	@Test
	public void approvalPreviewSaveAndReloadPreserveTheSameReference() throws Exception {
		Path root = folder.newFolder("save").toPath();
		byte[] primary = primary(root, SpotMeasurementMethod.FILTER, 900, 80, 40);
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20",
					inputs(spot("A", 1, false, new double[] { 900, 80, 40 }, SpotSampleFlags.OCCLUDED, 0, 0)));
			click(panel, "Preview calculation");
			assertEquals(ReferenceKind.DELAYED, panel.testingRow("A").reference.kind);
			assertTrue(panel.testingRow("A").reference.approved);
			assertFalse(panel.testingRow("A").reviewedByUser);
			click(panel, "Approve reference");
			Reference approved = panel.testingPlan().references.get(KEY.forSpot("A"));
			assertEquals(ReferenceKind.DELAYED, approved.kind);
			assertTrue(approved.approved);
			assertEquals(80, approved.value, 0);
			assertEquals(1, approved.timeSeconds, 0);
			click(panel, "Save fraction settings and references");
			assertFalse(panel.testingUnsaved());
			panel.referenceSource.setText("typed but not approved");
			assertTrue(panel.testingUnsaved());
			Properties broken = new Properties();
			broken.setProperty("version", "999");
			try (java.io.OutputStream out = Files.newOutputStream(root.resolve(SpotFractionStore.FILENAME))) {
				broken.storeToXML(out, "Future file");
			} catch (java.io.IOException ex) {
				throw new RuntimeException(ex);
			}
			click(panel, "Save fraction settings and references");
			assertTrue(panel.testingUnsaved());
			assertEquals(80, panel.testingPlan().references.get(KEY.forSpot("A")).value, 0);
			assertEquals(ReferenceKind.DELAYED, panel.testingPlan().references.get(KEY.forSpot("A")).kind);
			panel.unsavedChoiceForTest = UnsavedChoice.SAVE;
			assertFalse(panel.attemptClose());
			assertEquals(80, panel.testingPlan().references.get(KEY.forSpot("A")).value, 0);
		});
		assertArrayEquals(primary, Files.readAllBytes(root.resolve(SpotMeasurementMethod.FILTER.fileName())));
		assertFalse(Files.exists(root.resolve("SpotsFractionMeasurements.csv")));
		Properties onDisk = new Properties();
		try (java.io.InputStream in = Files.newInputStream(root.resolve(SpotFractionStore.FILENAME))) {
			onDisk.loadFromXML(in);
		}
		assertEquals("999", onDisk.getProperty("version"));
	}

	@Test
	public void successfulSaveReloadsTheApprovedReference() throws Exception {
		Path root = folder.newFolder("reload").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20",
					inputs(spot("A", 1, false, new double[] { 900, 80, 40 }, SpotSampleFlags.OCCLUDED, 0, 0)));
			click(panel, "Preview calculation");
			click(panel, "Approve reference");
			click(panel, "Save fraction settings and references");
			panel.unsavedChoiceForTest = UnsavedChoice.DISCARD;
			click(panel, "Restore saved fraction settings and references");
			Reference restored = panel.testingPlan().references.get(KEY.forSpot("A"));
			assertEquals(ReferenceKind.DELAYED, restored.kind);
			assertTrue(restored.approved);
			assertEquals(80, restored.value, 0);
			assertEquals(1, restored.timeSeconds, 0);
			assertFalse(panel.testingUnsaved());
		});
		Reference stored = SpotFractionStore.read(root).references.get(KEY.forSpot("A"));
		assertEquals(80, stored.value, 0);
		assertEquals(ReferenceKind.DELAYED, stored.kind);
		assertTrue(stored.approved);
	}

	@Test
	public void discardAndCancelKeepTheStateTheChoiceNames() throws Exception {
		Path root = folder.newFolder("choice").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "",
					inputs(spot("A", 1, false, new double[] { 900, 80 }, SpotSampleFlags.OCCLUDED, 0)));
			click(panel, "Preview calculation");
			click(panel, "Approve reference");
			panel.unsavedChoiceForTest = UnsavedChoice.CANCEL;
			panel.method.setSelectedItem(SpotMeasurementMethod.COLOR);
			assertEquals(SpotMeasurementMethod.FILTER, panel.method.getSelectedItem());
			assertEquals(80, panel.testingPlan().references.get(KEY.forSpot("A")).value, 0);
			assertTrue(panel.testingPlan().references.get(KEY.forSpot("A")).approved);
			panel.unsavedChoiceForTest = UnsavedChoice.CANCEL;
			assertFalse(panel.attemptClose());
			assertNotNull(panel.testingPlan());
			panel.unsavedChoiceForTest = UnsavedChoice.DISCARD;
			panel.method.setSelectedItem(SpotMeasurementMethod.COLOR);
			assertEquals(SpotMeasurementMethod.COLOR, panel.method.getSelectedItem());
			assertNull(panel.testingPlan());
			assertFalse(panel.testingUnsaved());
		});
	}

	@Test
	public void occlusionControlsUpdateExperimentOrSpotSettings() throws Exception {
		Path root = folder.newFolder("gaps").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20", inputs(
					spot("A", 1, false, new double[] { 100, 900, 100 }, 0, SpotSampleFlags.OCCLUDED, 0),
					spot("B", 1, false, new double[] { 100, 900, 100 }, 0, SpotSampleFlags.OCCLUDED, 0)));
			click(panel, "Preview calculation");
			assertTrue(Double.isFinite(panel.testingRow("A").remaining()[1]));
			assertTrue(Double.isFinite(panel.testingRow("B").remaining()[1]));
			panel.spotOverride.setSelected(true);
			panel.similar.setSelectedItem(GapPolicy.NONE);
			panel.changing.setSelectedItem(GapPolicy.NONE);
			click(panel, "Preview calculation");
			assertEquals(GapPolicy.NONE, panel.testingPlan().settings.get(KEY.forSpot("A")).similarGap);
			assertEquals(GapPolicy.LINEAR, panel.testingPlan().settings.get(KEY).similarGap);
			assertTrue(Double.isNaN(panel.testingRow("A").remaining()[1]));
			assertTrue(Double.isFinite(panel.testingRow("B").remaining()[1]));
		});
	}

	@Test
	public void chartSelectionUsesTheRawObservation() throws Exception {
		Path root = folder.newFolder("chart").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20",
					inputs(spot("A", 1, false, new double[] { 100, 900, 50 }, 0, SpotSampleFlags.OCCLUDED, 0)));
			click(panel, "Preview calculation");
			Row row = panel.testingRow("A");
			assertEquals(1, row.remaining()[0], 0);
			assertFalse(panel.fillReferenceFromSample(row, 1));
			assertEquals(Double.toString(row.reference.value), panel.referenceValue.getText());
			assertTrue(panel.fillReferenceFromSample(row, 2));
			assertEquals("50.0", panel.referenceValue.getText());
			assertEquals(Double.toString(row.input.result.getTimesSeconds()[2]), panel.referenceTime.getText());
			assertFalse(panel.referenceValue.getText().equals(Double.toString(row.remaining()[2])));
			click(panel, "Open Find hmax - initial reference");
			assertEquals(Step.REFERENCE, panel.testingStep());
			assertEquals(0, panel.mainTabs.getSelectedIndex());
		});
	}

	@Test
	public void imageMethodsIgnoreTheKymographBin() throws Exception {
		Path root = folder.newFolder("dirs").toPath();
		Path bin = folder.newFolder("dirs", "bin_20").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
			panel.useTestingTarget(root, "bin_20", null, SpotMeasurementMethod.FILTER, "signal");
			assertEquals(root, panel.target(0, SpotMeasurementMethod.FILTER).measures);
			assertEquals(root, panel.target(0, SpotMeasurementMethod.COLOR).measures);
			assertEquals(root, panel.target(0, SpotMeasurementMethod.X_LINES).measures);
			assertEquals(root, panel.target(0, SpotMeasurementMethod.RIM_LINES).measures);
			assertEquals(bin, panel.target(0, SpotMeasurementMethod.VERTICAL_LINE).measures);
		});
		assertEquals(root, FractionSession.measurementsDirectory(root, SpotMeasurementMethod.X_LINES, "bin_20"));
		assertEquals(root, FractionSession.measurementsDirectory(root, SpotMeasurementMethod.RIM_LINES, "bin_60"));
		assertEquals(bin, FractionSession.measurementsDirectory(root, SpotMeasurementMethod.VERTICAL_LINE, "bin_20"));
	}

	@Test
	public void batchKeepsSpotDecisionsAndStopLeavesTheRest() throws Exception {
		Path first = folder.newFolder("batch-a").toPath();
		Path second = folder.newFolder("batch-b").toPath();
		writeSignal(first, "A", new double[] { 100, 80 });
		writeSignal(second, "A", new double[] { 100, 80 });
		byte[] primaryBefore = Files.readAllBytes(first.resolve(SpotMeasurementMethod.FILTER.fileName()));
		SpotFractionPlan original = new SpotFractionPlan();
		original.settings.put(KEY, Settings.DEFAULT);
		original.settings.put(KEY.forSpot("A"), new Settings(GapPolicy.HOLD_PREVIOUS, GapPolicy.HOLD_PREVIOUS,
				TailPolicy.KEEP_MISSING, 600, Tolerance.PERCENT_REFERENCE, 8, 0, Illumination.NONE));
		original.references.put(KEY.forSpot("A"), new Reference(ReferenceKind.EXPLICIT, 100, 0, "External reference", true,
				"fingerprint", Collections.emptyList()));
		SpotFractionStore.write(first, original);
		SpotFractionPlan untouched = new SpotFractionPlan();
		untouched.settings.put(KEY, new Settings(GapPolicy.LINEAR, GapPolicy.LINEAR, TailPolicy.KEEP_MISSING, 600,
				Tolerance.ABSOLUTE, 42, 0, Illumination.NONE));
		SpotFractionStore.write(second, untouched);
		_DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
		Settings chosen = new Settings(GapPolicy.NONE, GapPolicy.NONE, TailPolicy.REVIEW, 120, Tolerance.ABSOLUTE, 3, 0,
				Illumination.NONE);
		int[] checks = { 0 };
		String summary = panel.executeBatch(
				Arrays.asList(new Target(0, "1: a", first, first, null), new Target(1, "2: b", second, second, null)),
				KEY, chosen, () -> checks[0]++ > 0);
		assertTrue(summary.startsWith("Stopped"));
		SpotFractionPlan saved = SpotFractionStore.read(first);
		assertEquals(GapPolicy.NONE, saved.settings.get(KEY).similarGap);
		assertEquals(TailPolicy.REVIEW, saved.settings.get(KEY).tail);
		assertEquals(GapPolicy.HOLD_PREVIOUS, saved.settings.get(KEY.forSpot("A")).similarGap);
		assertEquals(100, saved.references.get(KEY.forSpot("A")).value, 0);
		assertEquals(ReferenceKind.EXPLICIT, saved.references.get(KEY.forSpot("A")).kind);
		assertEquals(42, SpotFractionStore.read(second).settings.get(KEY).tolerance, 0);
		assertFalse(Files.exists(first.resolve("SpotsFractionMeasurements.csv")));
		assertArrayEquals(primaryBefore, Files.readAllBytes(first.resolve(SpotMeasurementMethod.FILTER.fileName())));
	}

	@Test
	public void reviewListSkipsImageBinsAndOpensTheSavedSpot() throws Exception {
		Path root = folder.newFolder("reviews").toPath();
		Path bin = folder.newFolder("reviews", "bin_20").toPath();
		SpotFractionPlan saved = new SpotFractionPlan();
		saved.review.add(new Review(KEY.forSpot("A"), "Initial reference is delayed or provisional; review required"));
		SpotFractionStore.write(root, saved);
		SpotFractionPlan decoy = new SpotFractionPlan();
		decoy.review.add(new Review(KEY.forSpot("Z"), "bin-only review"));
		SpotFractionStore.write(bin, decoy);
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "bin_20",
					inputs(spot("A", 1, false, new double[] { 900, 80 }, SpotSampleFlags.OCCLUDED, 0)));
			List<_DlgCalculateFractions_.SavedReview> imageOnly = panel.collectReviews(
					Collections.singletonList(panel.target(0, SpotMeasurementMethod.FILTER)), new StringBuilder());
			assertEquals(1, imageOnly.size());
			assertEquals("A", imageOnly.get(0).review.key.spot);
			List<_DlgCalculateFractions_.SavedReview> vertical = panel.collectReviews(
					Collections.singletonList(panel.target(0, SpotMeasurementMethod.VERTICAL_LINE)), new StringBuilder());
			assertEquals(2, vertical.size());
			click(panel, "Saved review list");
			panel.reviews.setRowSelectionInterval(0, 0);
			click(panel, "Open selected review item");
			assertEquals(Step.REVIEW, panel.testingStep());
			assertEquals(0, panel.mainTabs.getSelectedIndex());
			assertEquals("A", panel.spotPicker.getSelectedItem());
			assertEquals(SpotMeasurementMethod.FILTER, panel.method.getSelectedItem());
			assertEquals("signal", panel.quantity.getSelectedItem());
		});
	}

	@Test
	public void chartNeverClampsNegativeConsumptionAndMarksFilledSegmentsSeparately() {
		Row row = row(new double[] { 100, 900, 50, 120 }, new int[] { 0, 1, 0, 0 }, Settings.DEFAULT);
		XYSeriesCollection data = SpotFractionChart.data(row, SpotFractionChart.View.FRACTION_CONSUMED, false);
		assertNull(data.getY(0, 1));
		assertEquals(.25, data.getYValue(1, 1), 1e-12);
		assertEquals(-.2, data.getYValue(0, 3), 1e-12);
		assertEquals(1, data.getXValue(1, 1), 0);
		assertEquals(SpotSampleFlags.OCCLUDED, row.fractions.getObservationFlags()[1]);
	}

	@Test
	public void optionalVisualConnectionDoesNotChangeUnderlyingMissingValues() {
		Settings settings = new Settings(GapPolicy.NONE, GapPolicy.NONE, TailPolicy.KEEP_MISSING, 600,
				Tolerance.PERCENT_REFERENCE, 8, 0, Illumination.NONE);
		Row row = row(new double[] { 100, 900, 100 }, new int[] { 0, 1, 0 }, settings);
		XYSeriesCollection connected = SpotFractionChart.data(row, SpotFractionChart.View.FRACTION_CONSUMED, true);
		assertEquals(0, connected.getYValue(1, 1), 0);
		assertNull(connected.getY(0, 1));
		assertTrue(Double.isNaN(row.remaining()[1]));
		assertFalse(row.fractions.getEstimatedSamples()[1]);
		assertNull(SpotFractionChart.data(row, SpotFractionChart.View.FRACTION_CONSUMED, false).getY(1, 1));
	}

	@Test
	public void savingOneSelectionRetainsOtherMethodDecisionsAndSupportsRemovingAnOverride() {
		SpotFractionPlan saved = new SpotFractionPlan();
		SpotFractionPlan preview = new SpotFractionPlan();
		Key other = new Key(SpotMeasurementMethod.COLOR, "grey_signal", "");
		saved.settings.put(other, Settings.DEFAULT);
		saved.settings.put(keyForSpot(), Settings.DEFAULT);
		saved.review.add(new Review(other.forSpot("B"), "Other method still needs review"));
		preview.settings.put(KEY, Settings.DEFAULT);
		preview.review.add(new Review(KEY.forSpot("A"), "Initial occlusion"));
		SpotFractionPlan merged = _DlgCalculateFractions_.mergeSelection(saved, preview, KEY);
		assertTrue(merged.settings.containsKey(other));
		assertFalse(merged.settings.containsKey(keyForSpot()));
		assertEquals(2, merged.review.size());
	}

	@Test
	public void aggregatePlotsDoNotTreatVisualConnectionsAsCalculatedContributions() {
		Settings settings = new Settings(GapPolicy.NONE, GapPolicy.NONE, TailPolicy.KEEP_MISSING, 600,
				Tolerance.PERCENT_REFERENCE, 8, 0, Illumination.NONE);
		Row row = row(new double[] { 100, 900, 100 }, new int[] { 0, 1, 0 }, settings);
		plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Group group = plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation
				.build(Collections.singletonList(row.input), Collections.singletonList(row), KEY, new SpotFractionPlan()).get(0);
		XYSeriesCollection data = SpotFractionAggregateChart.data(group,
				plugins.fmp.multitools.experiment.spot.fraction.SpotFractionAggregation.Measure.SUM_CONSUMED);
		assertNull(data.getY(0, 1));
		assertNull(data.getY(1, 1));
		assertEquals(0, group.availableSpots()[1]);
	}

	private _DlgCalculateFractions_ workspace(Path root, String bin, List<Input> inputs) {
		_DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
		panel.synchronousForTest = true;
		panel.quantity.addItem("signal");
		panel.quantity.setSelectedItem("signal");
		panel.useTestingTarget(root, bin, inputs, SpotMeasurementMethod.FILTER, "signal");
		return panel;
	}

	@Test public void optionalQueueKeepsReviewedEstimatesEstimatedAndKeepsSelectionUntilNext() throws Exception {
		Path root = folder.newFolder("local-review").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(
					spot("A", 1, false, new double[] { 100, 80 }),
					spot("B", 1, false, new double[] { 999, 80 }, 1, 0),
					spot("C", 1, false, new double[] { 999, 60 }, 1, 0)));
			click(panel, "Preview calculation");
			assertEquals("Required review", panel.spotFilter.getSelectedItem());
			assertEquals(0, panel.spots.getRowCount());
			panel.spotFilter.setSelectedItem("Optional estimates");
			assertEquals(2, panel.spots.getRowCount());
			assertEquals("B", panel.spotPicker.getSelectedItem());
			assertTrue(panel.reviewSummary.getText().contains("2 optional estimates"));
			click(panel, "Review selected spot");
			assertEquals(Step.REFERENCE, panel.testingStep());
			click(panel, "Mark reviewed");
			assertEquals(1, panel.spots.getRowCount());
			assertEquals("B", panel.spotPicker.getSelectedItem());
			assertFalse(find(panel, "Review selected spot").isEnabled());
			assertTrue(panel.testingRow("B").reference.approved);
			assertEquals(plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceStatus.ESTIMATED, panel.testingRow("B").referenceStatus);
			assertTrue(panel.testingRow("B").reviewedByUser);
			click(panel, "Next review item");
			assertEquals("C", panel.spotPicker.getSelectedItem());
			assertEquals(Step.REFERENCE, panel.testingStep());
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.FAILED);
			click(panel, "Exclude failed deposit");
			assertEquals(0, panel.spots.getRowCount());
			assertTrue(panel.reviewSummary.getText().contains("0 required"));
			assertTrue(panel.reviewSummary.getText().contains("0 optional estimates"));
			assertTrue(panel.reviewSummary.getText().contains("1 excluded"));
			assertFalse(find(panel, "Next review item").isEnabled());
			panel.spotFilter.setSelectedItem("All spots");
			assertEquals(3, panel.spots.getRowCount());
			assertEquals("C", panel.spotPicker.getSelectedItem());
		});
	}

	@Test public void sortedQueueEnterDoubleClickAndNextPreserveUnapprovedDrafts() throws Exception {
		Path root = folder.newFolder("local-navigation").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(
					spot("A", 1, false, new double[] { 100, 80 }),
					spot("B", 1, false, new double[] { 999, 80 }, 1, 0),
					spot("C", 1, false, new double[] { 999, 60 }, 1, 0)));
			click(panel, "Preview calculation");
			panel.spotFilter.setSelectedItem("Optional estimates");
			panel.spots.getRowSorter().toggleSortOrder(0);
			panel.spots.getRowSorter().toggleSortOrder(0);
			panel.spots.setRowSelectionInterval(0, 0);
			assertEquals("C", panel.spotPicker.getSelectedItem());
			panel.spots.getActionMap().get("reviewSpot").actionPerformed(new java.awt.event.ActionEvent(panel.spots, 0, "reviewSpot"));
			assertEquals(Step.REFERENCE, panel.testingStep());
			panel.referenceValue.setText("77");
			click(panel, "Next review item");
			assertEquals("B", panel.spotPicker.getSelectedItem());
			assertFalse(panel.testingRow("C").reviewedByUser);
			assertEquals(60, panel.testingRow("C").reference.value, 0);
			panel.spotPicker.setSelectedItem("C");
			assertEquals("77", panel.referenceValue.getText());
			panel.showStep(Step.OVERVIEW);
			panel.spots.setSize(760, 120);
			java.awt.Rectangle cell = panel.spots.getCellRect(panel.spots.getSelectedRow(), 0, true);
			panel.spots.dispatchEvent(new java.awt.event.MouseEvent(panel.spots, java.awt.event.MouseEvent.MOUSE_CLICKED,
					System.currentTimeMillis(), 0, cell.x + 2, cell.y + 2, 2, false, java.awt.event.MouseEvent.BUTTON1));
			assertEquals(Step.REFERENCE, panel.testingStep());
			assertEquals("77", panel.referenceValue.getText());
			panel.spotFilter.setSelectedItem("All spots");
			assertEquals(3, panel.spots.getRowCount());
			panel.spotFilter.setSelectedItem("Optional estimates");
			assertEquals(2, panel.spots.getRowCount());
			assertEquals("77", panel.referenceValue.getText());
		});
	}

	@Test public void localReviewRoutesFinalGapsAndDoesNotHideMissingMeasurements() throws Exception {
		Path root = folder.newFolder("local-reasons").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false,
					new double[] { 100, 999 }, 0, SpotSampleFlags.OCCLUDED)));
			panel.tail.setSelectedItem(TailPolicy.REVIEW);
			click(panel, "Preview calculation");
			click(panel, "Review selected spot");
			assertEquals(Step.OCCLUSION, panel.testingStep());
			assertTrue(panel.spots.getValueAt(0, 3).toString().contains("Final occlusion"));
			Spot unavailable = new Spot(); unavailable.getProperties().setName("missing");
			_DlgCalculateFractions_ missing = workspace(root, "", Arrays.asList(new Input(unavailable, KEY.method)));
			click(missing, "Preview calculation");
			assertEquals(1, missing.spots.getRowCount());
			assertEquals("Collect measurements", missing.spots.getValueAt(0, 4));
			click(missing, "Review selected spot");
			assertEquals(Step.REVIEW, missing.testingStep());
			assertEquals(1, missing.issues.getRowCount());
			assertFalse(find(missing, "Approve reference").isEnabled());
		});
	}

	@Test public void referenceSituationsGuideActionsWithoutChangingTheCalculation() throws Exception {
		Path root = folder.newFolder("situations").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false,
					new double[] { 999, 80, 40 }, SpotSampleFlags.OCCLUDED, 0, 0)));
			click(panel, "Preview calculation");
			Reference reference = panel.testingRow("A").reference;
			assertEquals(_DlgCalculateFractions_.ReferenceSituation.HIDDEN, panel.referenceSituation.getSelectedItem());
			assertTrue(find(panel, "Borrow initial reference").isVisible());
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.FAILED);
			assertTrue(find(panel, "Exclude failed deposit").isVisible());
			assertFalse(find(panel, "Approve reference").isVisible());
			assertSame(reference, panel.testingRow("A").reference);
			panel.referenceSituation.setSelectedItem(_DlgCalculateFractions_.ReferenceSituation.PRECONSUMED);
			assertTrue(find(panel, "Estimate from comparable spots").isVisible());
			assertFalse(find(panel, "Exclude failed deposit").isVisible());
			assertSame(reference, panel.testingRow("A").reference);
		});
	}

	@Test public void originalChartAllowsReferenceSelectionWithoutAnExistingBaseline() throws Exception {
		Path root = folder.newFolder("no-baseline").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] { 0, 80, 40 })));
			click(panel, "Preview calculation");
			assertNull(panel.testingRow("A").reference);
			panel.showStep(Step.REFERENCE);
			click(panel, "Choose an observation on chart");
			assertTrue(panel.rawMeasurements.isSelected());
			assertEquals(1, panel.mainTabs.getSelectedIndex());
			assertFalse(panel.view.isEnabled());
			org.jfree.chart.ChartPanel chart = findChart(panel.mainTabs.getComponentAt(1));
			assertEquals(80, chart.getChart().getXYPlot().getDataset().getYValue(0, 1), 0);
			assertTrue(panel.fillReferenceFromSample(panel.testingRow("A"), 1));
			click(panel, "Open Find hmax - initial reference");
			assertTrue(panel.editReferenceFields.isSelected());
			assertEquals("80.0", panel.referenceValue.getText());
			assertNull(panel.testingRow("A").reference);
			click(panel, "Approve reference");
			assertEquals(80, panel.testingRow("A").reference.value, 0);
		});
	}

	@Test public void gapReviewDistinguishesEstimatesAndNonOcclusionsAndPreservesChartFocus() throws Exception {
		Path root = folder.newFolder("gaps").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false,
					new double[] { 100, 999, 100, 999, 80, 999 }, 0, SpotSampleFlags.OCCLUDED, 0,
					SpotSampleFlags.MISSING_IMAGE, 0, SpotSampleFlags.OCCLUDED)));
			click(panel, "Preview calculation");
			assertEquals(3, panel.gaps.getRowCount());
			assertEquals("Similar endpoints", panel.gaps.getValueAt(0, 5));
			assertEquals("Estimated (1 sample)", panel.gaps.getValueAt(0, 6));
			assertEquals("Other rejection / mixed causes", panel.gaps.getValueAt(1, 5));
			assertEquals("Missing", panel.gaps.getValueAt(1, 6));
			assertEquals("Final gap", panel.gaps.getValueAt(2, 5));
			panel.showStep(Step.OCCLUSION);
			panel.gaps.setRowSelectionInterval(0, 0);
			click(panel, "Show selected gap in Charts");
			org.jfree.chart.ChartPanel chart = findChart(panel.mainTabs.getComponentAt(1));
			assertFalse(chart.getChart().getXYPlot().getDomainMarkers(org.jfree.chart.ui.Layer.BACKGROUND).isEmpty());
			org.jfree.data.Range range = chart.getChart().getXYPlot().getDomainAxis().getRange();
			click(panel, "Return to calculation step");
			assertEquals(Step.OCCLUSION, panel.testingStep());
			panel.mainTabs.setSelectedIndex(1);
			assertEquals(range, chart.getChart().getXYPlot().getDomainAxis().getRange());
			assertArrayEquals(new double[] { 100, 999, 100, 999, 80, 999 },
					panel.testingRow("A").input.result.getQuantity("signal").getRawValues(), 0);
		});
	}

	private static org.jfree.chart.ChartPanel findChart(Component component) {
		if (component instanceof org.jfree.chart.ChartPanel) return (org.jfree.chart.ChartPanel) component;
		if (component instanceof Container) for (Component child : ((Container) component).getComponents()) {
			org.jfree.chart.ChartPanel chart = findChart(child);
			if (chart != null) return chart;
		}
		return null;
	}

	@Test public void undefinedReferencesStayRequiredEvenWhenTheUserHasInspectedThem() throws Exception {
		Path root = folder.newFolder("required-status").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {0, 0})));
			click(panel, "Preview calculation");
			assertEquals("Required review", panel.spotFilter.getSelectedItem()); assertEquals(1, panel.spots.getRowCount());
			click(panel, "Review selected spot"); click(panel, "Mark reviewed");
			assertEquals(1, panel.spots.getRowCount());
			assertEquals(plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceStatus.NOT_DEFINED,
					panel.testingRow("A").referenceStatus);
			assertTrue(panel.testingRow("A").reviewedByUser);
			assertEquals("Yes", panel.spots.getValueAt(0, 6));
			panel.spotFilter.setSelectedItem("Optional estimates"); assertEquals(0, panel.spots.getRowCount());
		});
	}

	@Test public void fullyConsumedTagIsReviewedInformationalAndCannotBeOverwrittenByReferenceControls() throws Exception {
		Path root = folder.newFolder("fully-consumed").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, true,
					new double[] {120, Double.NaN, 50}, 1, 2, 1)));
			click(panel, "Preview calculation"); assertEquals(0, panel.spots.getRowCount());
			panel.spotFilter.setSelectedItem("Optional estimates"); assertEquals(0, panel.spots.getRowCount());
			panel.spotFilter.setSelectedItem("All spots"); assertEquals(1, panel.spots.getRowCount());
			assertEquals("Yes", panel.spots.getValueAt(0, 6));
			assertTrue(panel.testingRow("A").fullyConsumed);
			assertEquals(_DlgCalculateFractions_.ReferenceSituation.FULLY_CONSUMED, panel.referenceSituation.getSelectedItem());
			assertFalse(find(panel, "Approve reference").isEnabled()); assertFalse(find(panel, "Mark reviewed").isEnabled());
			assertFalse(find(panel, "Review selected spot").isEnabled());
			XYSeriesCollection data = SpotFractionChart.data(panel.testingRow("A"), SpotFractionChart.View.FRACTION_CONSUMED, false);
			assertNull(data.getY(0, 0)); assertEquals(1, data.getYValue(1, 0), 0); assertEquals(1, data.getYValue(1, 1), 0);
			click(panel, "Save fraction settings and references");
			assertFalse(panel.testingUnsaved());
		});
	}

	@Test public void approvingAnUnchangedMaximumEstimateNeverPromotesItToADirectReference() throws Exception {
		Path root = folder.newFolder("estimated-approval").toPath();
		SwingUtilities.invokeAndWait(() -> {
			_DlgCalculateFractions_ panel = workspace(root, "", inputs(spot("A", 1, false, new double[] {100, 120, 60})));
			panel.referenceEstimation.setSelectedItem(ReferenceEstimation.OBSERVED_MAXIMUM);
			click(panel, "Preview calculation");
			assertFalse(panel.testingRow("A").reviewedByUser);
			panel.spotFilter.setSelectedItem("Optional estimates"); assertEquals(1, panel.spots.getRowCount());
			click(panel, "Review selected spot"); click(panel, "Approve reference");
			assertTrue(panel.testingRow("A").reviewedByUser);
			assertEquals(plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceStatus.ESTIMATED,
					panel.testingRow("A").referenceStatus);
			assertEquals(0, panel.spots.getRowCount()); click(panel, "Save fraction settings and references");
			click(panel, "Restore saved fraction settings and references");
			assertEquals(plugins.fmp.multitools.experiment.spot.fraction.SpotFractionPlan.ReferenceStatus.ESTIMATED,
					panel.testingRow("A").referenceStatus);
		});
	}

	private static void click(_DlgCalculateFractions_ panel, String label) {
		JButton button = find(panel, label);
		assertNotNull(label, button);
		assertTrue(label + " disabled: " + button.getToolTipText(), button.isEnabled());
		button.doClick();
	}

	private static JButton find(Container container, String label) {
		for (Component child : container.getComponents()) {
			if (child instanceof JButton && label.equals(((JButton) child).getText()))
				return (JButton) child;
			if (child instanceof Container) {
				JButton nested = find((Container) child, label);
				if (nested != null)
					return nested;
			}
		}
		return null;
	}

	private static Key keyForSpot() {
		return KEY.forSpot("A");
	}

	private byte[] primary(Path directory, SpotMeasurementMethod method, double... values) throws Exception {
		writeSignal(directory, "A", values);
		return Files.readAllBytes(directory.resolve(method.fileName()));
	}

	private static void writeSignal(Path directory, String spot, double[] values) throws Exception {
		SpotMethodResult result = new SpotMethodResult(SpotMeasurementMethod.FILTER, times(values.length),
				new double[values.length], "fraction", Collections.emptyMap(), Collections.singletonList(
						new SpotMeasuredQuantity("signal", "intensity", values, new int[values.length])));
		SpotMeasurementCsv.write(directory.resolve(SpotMeasurementMethod.FILTER.fileName()),
				Collections.singletonMap(spot, Collections.singletonMap(SpotMeasurementMethod.FILTER, result)));
	}

	private static double[] times(int count) {
		double[] times = new double[count];
		for (int i = 0; i < count; i++)
			times[i] = i;
		return times;
	}

	private Row row(double[] raw, int[] flags, Settings settings) {
		Spot spot = new Spot();
		spot.getProperties().setName("A");
		spot.getProperties().setCageID(1);
		double[] times = new double[raw.length];
		double[] fly = new double[raw.length];
		for (int i = 0; i < times.length; i++) {
			times[i] = i * 60.0;
			fly[i] = flags[i] == 0 ? 0 : 1;
		}
		spot.getMethodMeasurements().put(new SpotMethodResult(KEY.method, times, fly, "fraction", Collections.emptyMap(),
				Collections.singletonList(new SpotMeasuredQuantity("signal", "intensity", raw, flags))));
		SpotFractionPlan plan = new SpotFractionPlan();
		plan.settings.put(KEY, settings);
		return SpotFractionCalculator.calculate(inputs(spot), KEY, plan).get(0);
	}

	private void collect(Container container, Set<String> buttons, Set<String> tabs, StringBuilder copy) {
		if (container instanceof JTabbedPane) {
			JTabbedPane pane = (JTabbedPane) container;
			for (int i = 0; i < pane.getTabCount(); i++)
				tabs.add(pane.getTitleAt(i));
		}
		if (container instanceof JComboBox)
			return;
		for (Component child : container.getComponents()) {
			if (child instanceof JButton)
				buttons.add(((JButton) child).getText());
			if (child instanceof JTextArea)
				copy.append(((JTextArea) child).getText()).append('\n');
			if (child instanceof Container)
				collect((Container) child, buttons, tabs, copy);
		}
	}
}
