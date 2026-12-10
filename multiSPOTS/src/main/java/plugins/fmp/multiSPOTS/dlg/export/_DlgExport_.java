package plugins.fmp.multiSPOTS.dlg.export;

import java.awt.BorderLayout;
import java.awt.GridLayout;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

import icy.gui.component.PopupPanel;
import icy.system.thread.ThreadUtil;
import plugins.fmp.multiSPOTS.MultiSPOTS;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.ui.ExcelOptionsPanel;
import plugins.fmp.multitools.experiment.ui.TransferResultsHost;
import plugins.fmp.multitools.experiment.ui.TransferResultsPanel;
import plugins.fmp.multitools.tools.JComponents.Dialog;
import plugins.fmp.multitools.tools.JComponents.SelectedTabHeightPane;
import plugins.fmp.multitools.tools.JComponents.exceptions.FileDialogException;
import plugins.fmp.multitools.tools.results.ResultsOptions;
import plugins.fmp.multitools.tools.toExcel.SpotSecondaryExport;
import plugins.fmp.multitools.tools.toExcel.XLSExportMeasuresFromSpot;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedExportSupport;
import plugins.fmp.multitools.tools.toExcel.csv.CsvNormalizedSpotExport;
import plugins.fmp.multitools.tools.toExcel.enums.ExportLayoutMode;
import plugins.fmp.multitools.tools.toExcel.exceptions.ExcelExportException;

public class _DlgExport_ extends JPanel implements PropertyChangeListener {
	/**
	 * 
	 */
	private static final long serialVersionUID = -4296207607692017074L;
	public PopupPanel capPopupPanel = null;
	private JTabbedPane tabsPane = new SelectedTabHeightPane();
	public ExcelOptionsPanel excelOptionsPanel = new ExcelOptionsPanel(ExcelOptionsPanel.Features.spots96Defaults());
	private SpotsAreasPanel spotsAreasPanel = new SpotsAreasPanel();
	private AggregatedSpotsAreasPanel aggregatedSpotsAreasPanel = new AggregatedSpotsAreasPanel();
	private TransferResultsPanel transferResultsPanel = null;
	// private CagesAreas cagesAreas = new CagesAreas();
	// TODO _CAGES private Move tabMove = new Move();
	private MultiSPOTS parent0 = null;

	public void init(JPanel mainPanel, String string, MultiSPOTS parent0) {
		this.parent0 = parent0;

		capPopupPanel = new PopupPanel(string);
		JPanel capPanel = capPopupPanel.getMainPanel();
		capPanel.setLayout(new BorderLayout());
		capPopupPanel.collapse();
		mainPanel.add(capPopupPanel);
		GridLayout capLayout = new GridLayout(4, 2);

		excelOptionsPanel.init(capLayout);
		tabsPane.addTab("Common options", null, excelOptionsPanel, "Define common options");

		spotsAreasPanel.init(capLayout);
		tabsPane.addTab("Spots", null, spotsAreasPanel, "Export measures made on spots to file");
		spotsAreasPanel.addPropertyChangeListener(this);

		aggregatedSpotsAreasPanel.init();
		tabsPane.addTab("Aggregated spots", null, aggregatedSpotsAreasPanel,
				"Export saved consumption fractions and aggregates");
		aggregatedSpotsAreasPanel.addPropertyChangeListener(this);

		transferResultsPanel = new TransferResultsPanel(parent0.expListComboLazy, new TransferResultsHost() {
			@Override
			public void closeAllExperimentsForTransfer() {
				parent0.dlgBrowse.browsePanel.closeAllExperimentsForTransfer();
			}

			@Override
			public void reloadExperimentsFromExperimentXml(java.util.List<String> experimentXmlPaths) {
				parent0.dlgBrowse.browsePanel.reloadExperimentsFromExperimentXml(experimentXmlPaths);
			}

			@Override
			public void openExperimentAtIndex(int index) {
				parent0.dlgBrowse.browsePanel.openExperimentAtIndex(index);
			}
		});
		tabsPane.addTab("Transfer results", null, transferResultsPanel,
				"Export/Import results to/from another location");

//		cagesAreas.init(capLayout);
//		tabsPane.addTab("Cages", null, cagesAreas, "Export measures made on cages to file");
//		cagesAreas.addPropertyChangeListener(this);

// TODO _CAGES tabMove.init(capLayout);
// TODO _CAGES tabsPane.addTab("Move", null, tabMove, "Export fly positions to file");
// TODO _CAGES tabMove.addPropertyChangeListener(this);

		capPanel.add(tabsPane);
		tabsPane.setSelectedIndex(0);
		tabsPane.addChangeListener(e -> {
			capPopupPanel.revalidate();
			SwingUtilities.invokeLater(() -> {
				parent0.mainFrame.revalidate();
				parent0.mainFrame.pack();
				parent0.mainFrame.repaint();
			});
		});

		capPopupPanel.addComponentListener(new ComponentAdapter() {
			@Override
			public void componentResized(ComponentEvent e) {
				parent0.mainFrame.revalidate();
				parent0.mainFrame.pack();
				parent0.mainFrame.repaint();
			}
		});
	}

	@Override
	public void propertyChange(PropertyChangeEvent evt) {
		Experiment exp = (Experiment) parent0.expListComboLazy.getSelectedItem();
		if (exp == null)
			return;

		if (evt.getPropertyName().equals("EXPORT_AGGREGATED_SPOTSMEASURES")) {
			startExport(exp, "_spots_aggregate.xlsx", "measure_spot_consumption", true);
		} else if (evt.getPropertyName().equals("EXPORT_SPOTSMEASURES")) {
			startExport(exp, "_spotsareas.xlsx", "measure_spots", false);
		}
	}

	private void startExport(Experiment exp, String xlsxPattern, String csvDescriptor,
			boolean secondary) {
		boolean csv = excelOptionsPanel.isExportLayoutNormalized();
		String file = csv ? defineCsvFolderName(exp, csvDescriptor) : defineXlsFileName(exp, xlsxPattern);
		if (file == null) {
			return;
		}
		updateParametersCurrentExperiment(exp);
		// Snapshot Swing controls before dispatching the export to a background thread.
		ResultsOptions o = secondary ? getAggregatedSpotsOptions(exp) : getSpotsOptions(exp);
		boolean fractions = secondary && aggregatedSpotsAreasPanel.includeFractions();
		boolean aggregates = secondary ? aggregatedSpotsAreasPanel.includeAggregates() : spotsAreasPanel.includeGroups();
		ThreadUtil.bgRun(new Runnable() {
			@Override
			public void run() {
				try {
					if (o.exportLayoutMode == ExportLayoutMode.NORMALIZED) {
						Path folder = CsvNormalizedExportSupport.resolveCsvFolder(file);
						if (secondary) {
							SpotSecondaryExport.exportCsv(folder, o, fractions, aggregates);
						} else {
							CsvNormalizedSpotExport.exportToFolder(folder, o, aggregates);
						}
					} else if (secondary) {
						SpotSecondaryExport.exportExcel(Paths.get(file), o, fractions, aggregates);
					} else {
						new XLSExportMeasuresFromSpot().exportToFile(file, o);
					}
				} catch (ExcelExportException e) {
					SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(_DlgExport_.this,
							e.getMessage(), "Export failed", JOptionPane.ERROR_MESSAGE));
				}
			}
		});
	}

	private static final DateTimeFormatter EXPORT_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");

	private String defineCsvFolderName(Experiment exp, String csvDescriptor) {
		Path directory = getExportSourceDirectory(exp);
		String parentDir = getExportParentDirectory(directory).toString();
		String tentativeName = LocalDateTime.now().format(EXPORT_STAMP) + "_" + csvDescriptor;
		try {
			return Dialog.saveDirectoryAs(tentativeName, parentDir);
		} catch (FileDialogException e) {
			e.printStackTrace();
		}
		return Paths.get(parentDir, tentativeName).toString();
	}

	private String defineXlsFileName(Experiment exp, String pattern) {
		Path directory = getExportSourceDirectory(exp);
		Path folderName = directory.getFileName();
		String tentativeName = (folderName == null ? "export" : folderName.toString()) + pattern;
		try {
			return Dialog.saveFileAs(tentativeName, getExportParentDirectory(directory).toString(), "xlsx");
		} catch (FileDialogException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			return null;
		}
	}

	private Path getExportSourceDirectory(Experiment exp) {
		String image = exp.getSeqCamData() == null ? null : exp.getSeqCamData().getFileNameFromImageList(0);
		if (image != null) {
			Path directory = Paths.get(image).toAbsolutePath().getParent();
			if (directory != null) {
				return directory;
			}
		}
		String results = exp.getResultsDirectory();
		return Paths.get(results == null ? "." : results).toAbsolutePath().normalize();
	}

	private Path getExportParentDirectory(Path directory) {
		return directory.getParent() == null ? directory : directory.getParent();
	}

	private void updateParametersCurrentExperiment(Experiment exp) {
		parent0.dlgExperiment.infosPanel.getExperimentInfosFromDialog(exp);
	}

	private ResultsOptions getSpotsOptions(Experiment exp) {
		ResultsOptions resultsOptions = new ResultsOptions();

		spotsAreasPanel.applyTo(resultsOptions);
		if (excelOptionsPanel.isExportLayoutNormalized())
			resultsOptions.relativeToMaximum = false;
		resultsOptions.spotAggregateByStimulusConc = false;
		resultsOptions.resultType = null;
		getCommonOptions(resultsOptions, exp);

		return resultsOptions;
	}

	private ResultsOptions getAggregatedSpotsOptions(Experiment exp) {
		ResultsOptions resultsOptions = new ResultsOptions();
		aggregatedSpotsAreasPanel.applyTo(resultsOptions);
		getCommonOptions(resultsOptions, exp);
		return resultsOptions;
	}

	private void getCommonOptions(ResultsOptions resultsOptions, Experiment exp) {
		resultsOptions.transpose = excelOptionsPanel.isTranspose();
		resultsOptions.exportLayoutMode = excelOptionsPanel.isExportLayoutNormalized() ? ExportLayoutMode.NORMALIZED
				: ExportLayoutMode.WIDE;
		resultsOptions.forceCsvBinGrid = excelOptionsPanel.isForceCsvBinGrid();
		resultsOptions.buildExcelStepMs = excelOptionsPanel.getExcelBuildStep();
		resultsOptions.buildExcelUnitMs = excelOptionsPanel.getBinUnitMs();
		resultsOptions.fixedIntervals = excelOptionsPanel.getIsFixedFrame();
		resultsOptions.startAll_Ms = excelOptionsPanel.getStartAllMs();
		resultsOptions.endAll_Ms = excelOptionsPanel.getEndAllMs();
		resultsOptions.exportAllFiles = excelOptionsPanel.isExportAllFiles();

		resultsOptions.expList = parent0.expListComboLazy;
		resultsOptions.expList.expListBinSubDirectory = exp.getBinSubDirectory();
		if (excelOptionsPanel.isExportAllFiles()) {
			resultsOptions.firstExp = 0;
			int itemCount = resultsOptions.expList.getItemCount();
			resultsOptions.lastExp = (itemCount > 0) ? itemCount - 1 : 0;
		} else {
			int selectedIndex = parent0.expListComboLazy.getSelectedIndex();
			resultsOptions.firstExp = (selectedIndex >= 0) ? selectedIndex : 0;
			resultsOptions.lastExp = resultsOptions.firstExp;
		}
		resultsOptions.experimentIndexFirst = resultsOptions.firstExp;
		resultsOptions.experimentIndexLast = resultsOptions.lastExp;
	}
}
