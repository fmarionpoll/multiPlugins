package plugins.fmp.multiSPOTS.dlg.define_spots;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.Rectangle;
import java.util.ArrayList;

import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;
import javax.swing.event.ListSelectionEvent;
import javax.swing.event.ListSelectionListener;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;

import icy.gui.frame.IcyFrame;
import icy.roi.ROI;
import icy.roi.ROI2D;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.cages.CageTable;
import plugins.fmp.multitools.experiment.cages.Cages;
import plugins.fmp.multitools.experiment.spots.Spots;
import plugins.fmp.multitools.tools.JComponents.JComboBoxExperimentLazy;
import plugins.fmp.multitools.tools.JComponents.RefreshGlyphButtonFactory;

public class InfosCageTable extends JPanel implements ListSelectionListener {
	/**
	 * 
	 */
	private static final long serialVersionUID = 7599620793495187279L;
	IcyFrame dialogFrame = null;
	private CageTable cageTable = null;
	private JButton copyButton = new JButton("Copy table");
	private JButton pasteButton = new JButton("Paste");
	private JButton updateButton = RefreshGlyphButtonFactory
			.createTableRefreshButton("Refresh cage table from current experiment");
	private JButton selectedCageButton = new JButton("Locate selected cage");

	private JButton duplicateAllButton = new JButton("Cage to all");
	private JButton duplicateCellToAllButton = new JButton("Cell to all");
	private JComboBoxExperimentLazy expListComboLazy = null;
	private Cages cagesArrayCopy = null;

	// -------------------------

	public void initialize(JComboBoxExperimentLazy expListComboLazy) {
		this.expListComboLazy = expListComboLazy;
		cageTable = new CageTable(expListComboLazy);
		cageTable.setPreferredScrollableViewportSize(new Dimension(500, 400));
		cageTable.setFillsViewportHeight(true);
		TableColumnModel columnModel = cageTable.getColumnModel();
		for (int i = 0; i < 2; i++)
			setFixedColumnProperties(columnModel.getColumn(i));
		JScrollPane scrollPane = new JScrollPane(cageTable);
		cageTable.getSelectionModel().addListSelectionListener(this);

		JPanel topPanel = new JPanel(new GridLayout(2, 1));
		FlowLayout flowLayout = new FlowLayout(FlowLayout.LEFT);
		JPanel panel1 = new JPanel(flowLayout);
		panel1.add(copyButton);
		panel1.add(pasteButton);
		panel1.add(updateButton);
		panel1.add(selectedCageButton);
		topPanel.add(panel1);

		JPanel panel2 = new JPanel(flowLayout);
		panel2.add(new JLabel("Duplicate:"));
		panel2.add(duplicateCellToAllButton);
		panel2.add(duplicateAllButton);
		topPanel.add(panel2);

		JPanel tablePanel = new JPanel();
		tablePanel.add(scrollPane);

		dialogFrame = new IcyFrame("Cages properties", true, true);
		dialogFrame.add(topPanel, BorderLayout.NORTH);
		dialogFrame.add(tablePanel, BorderLayout.CENTER);

		dialogFrame.pack();
		dialogFrame.addToDesktopPane();
		dialogFrame.requestFocus();
		dialogFrame.center();
		dialogFrame.setVisible(true);
		defineActionListeners();

		pasteButton.setEnabled(cagesArrayCopy != null);
	}

	void refreshSpotDerivedColumns() {
		refreshCageTable();
	}

	private void refreshCageTable() {
		if (cageTable != null && cageTable.cageTableModel != null) {
			cageTable.cageTableModel.fireTableDataChanged();
		}
	}

	private void defineActionListeners() {
		updateButton.addActionListener(e -> refreshCageTable());

		copyButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null) {
				cagesArrayCopy = exp.getCages();
				pasteButton.setEnabled(true);
			}
		});

		pasteButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null) {
				for (Cage cageFrom : cagesArrayCopy.cagesList) {
					cageFrom.valid = false;
					for (Cage cageTo : exp.getCages().cagesList) {
						if (!cageFrom.getRoi().getName().equals(cageTo.getRoi().getName()))
							continue;
						cageFrom.valid = true;
						cageTo.getProperties().copy(cageFrom.prop);
					}
				}
				cageTable.cageTableModel.fireTableDataChanged();
			}
		});

		duplicateAllButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null) {
				duplicateCageToAll(exp);
			}
		});

		duplicateCellToAllButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null) {
				duplicateCellToAll(exp);
			}
		});

		selectedCageButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null) {
				ArrayList<ROI> roiList = exp.getSeqCamData().getSequence().getSelectedROIs();
				if (roiList.size() > 0) {
					Cage cage = null;
					Spots allSpots = exp.getSpots();
					for (ROI roi : roiList) {
						String name = roi.getName();
						if (name.contains("cage")) {
							cage = exp.getCages().getCageFromName(name);
							break;
						}
						if (name.contains("spot")) {
							cage = exp.getCages().getCageFromSpotROIName(name, allSpots);
							break;
						}
					}

					if (cage != null) {
						selectRowFromCage(cage);
					}
				}
			}
		});

		refreshCageTable();
	}

	public boolean isDialogOpen() {
		return dialogFrame != null && dialogFrame.isVisible();
	}

	public void close() {
		dialogFrame.close();
		Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
		if (exp != null) {
			exp.saveCages_File();
		}
	}

	private void setFixedColumnProperties(TableColumn column) {
		column.setResizable(false);
		column.setPreferredWidth(50);
		column.setMaxWidth(50);
		column.setMinWidth(30);
	}

	private void focusCageRoiOnSequence(Cage cage) {
		Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}
		if (cage == null) {
			return;
		}
		ROI2D roi = cage.getRoi();
		if (roi == null) {
			return;
		}
		exp.getSeqCamData().getSequence().setFocusedROI(roi);
		exp.getSeqCamData().centerDisplayOnRoi(roi);
		roi.setSelected(true);
	}

	public void selectRowFromCage(Cage cage) {
		selectCageRow(cage, true);
	}

	/**
	 * Highlights {@code cage} without {@link #valueChanged}, which recenters the camera on the cage ROI.
	 */
	public void selectRowFromCageWithoutNavigation(Cage cage) {
		selectCageRow(cage, false);
	}

	private void selectCageRow(Cage cage, boolean navigate) {
		if (cage == null || cage.getRoi() == null) {
			return;
		}
		String cageName = cage.getRoi().getName();
		int nrows = cageTable.getRowCount();
		int selectedRow = -1;
		for (int i = 0; i < nrows; i++) {
			String name = (String) cageTable.getValueAt(i, 0);
			if (name.equals(cageName)) {
				selectedRow = i;
				break;
			}
		}
		if (selectedRow < 0) {
			return;
		}
		if (navigate) {
			cageTable.setRowSelectionInterval(selectedRow, selectedRow);
		} else {
			ListSelectionModel sm = cageTable.getSelectionModel();
			sm.removeListSelectionListener(this);
			try {
				cageTable.setRowSelectionInterval(selectedRow, selectedRow);
			} finally {
				sm.addListSelectionListener(this);
			}
		}
		Rectangle rect = new Rectangle(cageTable.getCellRect(selectedRow, 0, true));
		rect.height = rect.height * 2;
		cageTable.scrollRectToVisible(rect);
		if (navigate && dialogFrame != null) {
			dialogFrame.toFront();
		}
	}

	@Override
	public void valueChanged(ListSelectionEvent e) {
		if (e.getValueIsAdjusting()) {
			return;
		}
		ListSelectionModel lsm = (ListSelectionModel) e.getSource();
		if (lsm.isSelectionEmpty()) {
			return;
		}
		int rowIndex = lsm.getMinSelectionIndex();
		if (rowIndex < 0) {
			return;
		}
		Cage cage = cageTable.cageTableModel.getCageAt(rowIndex);
		focusCageRoiOnSequence(cage);
	}

	private void duplicateCageToAll(Experiment exp) {
		int rowIndex = cageTable.getSelectedRow();
		int columnIndex = cageTable.getSelectedColumn();
		if (rowIndex < 0 || columnIndex < 0) {
			return;
		}
		Object value = cageTable.cageTableModel.getValueAt(rowIndex, columnIndex);
		int n = exp.getCages().getCageList().size();
		for (int r = 0; r < n; r++) {
			cageTable.cageTableModel.setValueAt(value, r, columnIndex);
		}
	}

	private void duplicateCellToAll(Experiment exp) {
		Cages allCages = exp.getCages();
		int columnIndex = cageTable.getSelectedColumn();
		int rowIndex = cageTable.getSelectedRow();
		if (rowIndex < 0 || columnIndex < 0)
			return;

		Object value = cageTable.cageTableModel.getValueAt(rowIndex, columnIndex);
		for (Cage cage : allCages.getCageList()) {
			cageTable.cageTableModel.setValueAt(value, cage, columnIndex);
		}
		cageTable.cageTableModel.fireTableDataChanged();
	}

}
