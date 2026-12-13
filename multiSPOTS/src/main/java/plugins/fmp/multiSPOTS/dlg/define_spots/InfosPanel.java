package plugins.fmp.multiSPOTS.dlg.define_spots;

import java.awt.FlowLayout;
import java.awt.GridLayout;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.event.TableModelListener;

import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.spots.SpotTable;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.tools.JComponents.JComboBoxExperimentLazy;

public class InfosPanel extends JPanel {
	/**
	 * 
	 */
	private static final long serialVersionUID = 4950182090521600937L;

	private JButton editCagesButton = new JButton("Edit cages infos...");
	private JButton editSpotsButton = new JButton("Edit spots infos...");
	private InfosCageTable infosCageTable = null;
	private InfosSpotTable infosSpotTable = null;
	private JComboBoxExperimentLazy expListComboLazy = null;
	private TableModelListener spotChangesRefreshCagesListener = null;

	void init(GridLayout gridLayout, JComboBoxExperimentLazy expListComboLazy) {
		setLayout(gridLayout);
		this.expListComboLazy = expListComboLazy;

		FlowLayout layoutLeft = new FlowLayout(FlowLayout.LEFT);
		layoutLeft.setVgap(0);

		JPanel panel01 = new JPanel(layoutLeft);
		panel01.add(editCagesButton);
		add(panel01);

		JPanel panel02 = new JPanel(layoutLeft);
		panel02.add(editSpotsButton);
		add(panel02);

		declareListeners();
	}

	private void declareListeners() {
		editCagesButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null)
				editCagesInfos(exp);
		});

		editSpotsButton.addActionListener(e -> {
			Experiment exp = (Experiment) expListComboLazy.getSelectedItem();
			if (exp != null)
				editSpotsInfos(exp);
		});
	}

	void editCagesInfos(Experiment exp) {
		if (infosCageTable != null) {
			infosCageTable.close();
		}
		infosCageTable = new InfosCageTable();
		infosCageTable.initialize(expListComboLazy);
		infosCageTable.requestFocus();
		attachSpotListenerForCagesRefresh();
	}

	void editSpotsInfos(Experiment exp) {
		detachSpotListenerForCagesRefresh();
		if (infosSpotTable != null) {
			infosSpotTable.close();
		}
		infosSpotTable = new InfosSpotTable();
		infosSpotTable.initialize(expListComboLazy);
		infosSpotTable.requestFocus();
		attachSpotListenerForCagesRefresh();
	}

	private void detachSpotListenerForCagesRefresh() {
		if (spotChangesRefreshCagesListener == null) {
			return;
		}
		if (infosSpotTable != null) {
			SpotTable st = infosSpotTable.getSpotTable();
			if (st != null && st.spotTableModel != null) {
				st.spotTableModel.removeTableModelListener(spotChangesRefreshCagesListener);
			}
		}
		spotChangesRefreshCagesListener = null;
	}

	private void attachSpotListenerForCagesRefresh() {
		if (infosSpotTable == null) {
			return;
		}
		SpotTable st = infosSpotTable.getSpotTable();
		if (st == null || st.spotTableModel == null) {
			return;
		}
		detachSpotListenerForCagesRefresh();
		spotChangesRefreshCagesListener = e -> {
			if (infosCageTable != null) {
				infosCageTable.refreshSpotDerivedColumns();
			}
		};
		st.spotTableModel.addTableModelListener(spotChangesRefreshCagesListener);
	}

	public void selectCage(Cage cage) {
		if (infosCageTable == null)
			return;
		infosCageTable.selectRowFromCage(cage);
	}

	/**
	 * Highlights {@code cage} in the cages table without recentering the camera on the cage ROI.
	 */
	public void highlightCageInTable(Cage cage) {
		if (infosCageTable == null || cage == null)
			return;
		infosCageTable.selectRowFromCageWithoutNavigation(cage);
	}

	public void selectCageIfOpen(Cage cage) {
		if (infosCageTable == null || !infosCageTable.isDialogOpen()) {
			return;
		}
		infosCageTable.selectRowFromCage(cage);
	}

	public void selectFirstSpotIfOpen(Spot spot) {
		if (infosSpotTable == null || !infosSpotTable.isDialogOpen() || spot == null) {
			return;
		}
		infosSpotTable.selectRowFromSpotWithoutNavigation(spot);
		infosSpotTable.bringToFront();
	}

	public void selectSpot(Spot spot) {
		if (infosSpotTable == null)
			return;
		infosSpotTable.selectRowFromSpot(spot);
	}

	/**
	 * Highlights {@code spot} in the spots infos table when that dialog has been opened at least once
	 * ({@code infosSpotTable} exists). Does not run table-driven sequence navigation.
	 */
	public void highlightSpotInInfosTableIfOpen(Spot spot) {
		if (infosSpotTable == null) {
			return;
		}
		infosSpotTable.selectRowFromSpotWithoutNavigation(spot);
	}
}