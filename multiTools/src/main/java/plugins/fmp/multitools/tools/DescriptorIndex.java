package plugins.fmp.multitools.tools;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;

import icy.gui.frame.progress.ProgressFrame;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.ExperimentProperties;
import plugins.fmp.multitools.experiment.LazyExperiment;
import plugins.fmp.multitools.experiment.cage.Cage;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.experiment.spots.Spots;
import plugins.fmp.multitools.tools.JComponents.JComboBoxExperimentLazy;
import plugins.fmp.multitools.tools.toExcel.enums.EnumXLSColumnHeader;

public class DescriptorIndex {

	private volatile boolean ready = false;
	private static final String EMPTY_SENTINEL = "..";

	private Map<String, ExperimentProperties> propertiesByResultsDir = new HashMap<String, ExperimentProperties>();
	private EnumMap<EnumXLSColumnHeader, TreeSet<String>> distinctByField = new EnumMap<EnumXLSColumnHeader, TreeSet<String>>(
			EnumXLSColumnHeader.class);

	public DescriptorIndex() {
		initializeDistinctMaps();
	}

	private static boolean aggregatesFromLiveCageOrSpotFiles(EnumXLSColumnHeader field) {
		switch (field) {
		case CAGE_SEX:
		case CAGE_STRAIN:
		case CAGE_AGE:
		case SPOT_STIM:
		case SPOT_CONC:
		case SPOT_VOLUME:
			return true;
		default:
			return false;
		}
	}

	private void initializeDistinctMaps() {
		distinctByField.put(EnumXLSColumnHeader.EXP_EXPT, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_ID, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_STIM1, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_CONC1, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_STRAIN, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_SEX, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_STIM2, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.EXP_CONC2, new TreeSet<String>());
		// Also cache cage and spot descriptors
		distinctByField.put(EnumXLSColumnHeader.CAGE_SEX, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.CAGE_STRAIN, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.CAGE_AGE, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.SPOT_STIM, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.SPOT_CONC, new TreeSet<String>());
		distinctByField.put(EnumXLSColumnHeader.SPOT_VOLUME, new TreeSet<String>());
	}

	public void clear() {
		ready = false;
		propertiesByResultsDir.clear();
		for (TreeSet<String> set : distinctByField.values())
			set.clear();
	}

	public boolean isReady() {
		return ready;
	}

	public void preloadFromCombo(final JComboBoxExperimentLazy combo, final Runnable onDone) {
		preloadFromCombo(combo, onDone, null, true);
	}

	/**
	 * Like {@link #preloadFromCombo(JComboBoxExperimentLazy, Runnable)} but updates
	 * optional progress (EDT) while scanning each experiment.
	 */
	public void preloadFromCombo(final JComboBoxExperimentLazy combo, final Runnable onDone,
			final ProgressFrame progressFrame) {
		preloadFromCombo(combo, onDone, progressFrame, true);
	}

	/**
	 * Rebuilds the descriptor index from the experiments in {@code combo}.
	 *
	 * @param scanLiveCageSpotDescriptors when {@code false}, cage/spot distinct values are kept
	 *        from the current index (snapshot before this run) and only experiment-level descriptors
	 *        are rescanned — use after edits that cannot change cage/spot files while the index was
	 *        already {@link #isReady()}.
	 */
	public void preloadFromCombo(final JComboBoxExperimentLazy combo, final Runnable onDone,
			final ProgressFrame progressFrame, final boolean scanLiveCageSpotDescriptors) {
		final EnumMap<EnumXLSColumnHeader, TreeSet<String>> cageSpotFrozen;
		if (scanLiveCageSpotDescriptors) {
			clear();
			cageSpotFrozen = null;
		} else {
			cageSpotFrozen = copyLiveCageSpotSnapshot();
			synchronized (this) {
				ready = false;
				propertiesByResultsDir.clear();
			}
		}
		final int nitems = combo.getItemCount();
		new SwingWorker<Void, Void>() {
			@Override
			protected Void doInBackground() throws Exception {
				// Build local structures to avoid partial reads
				Map<String, ExperimentProperties> propsLocal = new HashMap<String, ExperimentProperties>(nitems);
				EnumMap<EnumXLSColumnHeader, TreeSet<String>> distinctLocal = new EnumMap<EnumXLSColumnHeader, TreeSet<String>>(
						EnumXLSColumnHeader.class);
				for (Map.Entry<EnumXLSColumnHeader, TreeSet<String>> e : distinctByField.entrySet())
					distinctLocal.put(e.getKey(), new TreeSet<String>());

				for (int i = 0; i < nitems; i++) {
					if (progressFrame != null) {
						final int step = i + 1;
						SwingUtilities.invokeLater(() -> {
							progressFrame.setMessage(String.format("Indexing experiment descriptors %d / %d", step, nitems));
							progressFrame.setPosition((double) step / Math.max(1, nitems));
						});
					}
					Experiment exp = combo.getItemAtNoLoad(i);
					if (exp == null)
						continue;
					String resDir = exp.getResultsDirectory();
					Map<EnumXLSColumnHeader, List<String>> preDicts = DescriptorsIO.readDescriptors(resDir);
					if (preDicts != null && !preDicts.isEmpty()) {
						for (Map.Entry<EnumXLSColumnHeader, List<String>> e : preDicts.entrySet()) {
							if (aggregatesFromLiveCageOrSpotFiles(e.getKey()))
								continue;
							TreeSet<String> set = distinctLocal.get(e.getKey());
							if (set != null)
								set.addAll(e.getValue());
						}
					} else {
						ExperimentProperties props = null;
						if (exp instanceof LazyExperiment) {
							LazyExperiment lexp = (LazyExperiment) exp;
							lexp.loadPropertiesIfNeeded();
							props = lexp.getCachedProperties();
						} else {
							exp.loadExperimentDescriptors();
							props = exp.getProperties();
						}
						if (props != null && resDir != null) {
							propsLocal.put(resDir, props);
							updateDistinctLocal(distinctLocal, props);
						}
					}

					if (scanLiveCageSpotDescriptors && resDir != null) {
						try {
							Experiment descriptions = DescriptorsIO.readCageSpotDescriptions(exp);
							if (descriptions.getCages() != null && descriptions.getCages().cagesList != null) {
								Spots allSpots = descriptions.getSpots();
								for (Cage cage : descriptions.getCages().cagesList) {
									addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.CAGE_SEX),
											cage.getField(EnumXLSColumnHeader.CAGE_SEX));
									addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.CAGE_STRAIN),
											cage.getField(EnumXLSColumnHeader.CAGE_STRAIN));
									addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.CAGE_AGE),
											cage.getField(EnumXLSColumnHeader.CAGE_AGE));
									if (allSpots != null) {
										List<Spot> spots = cage.getSpotList(allSpots);
										if (spots != null && !spots.isEmpty()) {
											for (Spot spot : spots) {
												addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.SPOT_STIM),
														spot.getField(EnumXLSColumnHeader.SPOT_STIM));
												addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.SPOT_CONC),
														spot.getField(EnumXLSColumnHeader.SPOT_CONC));
												addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.SPOT_VOLUME),
														spot.getField(EnumXLSColumnHeader.SPOT_VOLUME));
											}
										}
									}
								}
							}
						} catch (Exception ex) {
							// Ignore malformed per-experiment cage files
						}
					}
				}

				if (cageSpotFrozen != null) {
					for (Map.Entry<EnumXLSColumnHeader, TreeSet<String>> e : cageSpotFrozen.entrySet()) {
						distinctLocal.put(e.getKey(), new TreeSet<String>(e.getValue()));
					}
				}

				// Publish
				synchronized (DescriptorIndex.this) {
					propertiesByResultsDir.clear();
					propertiesByResultsDir.putAll(propsLocal);
					for (EnumXLSColumnHeader field : distinctByField.keySet()) {
						TreeSet<String> set = distinctByField.get(field);
						set.clear();
						set.addAll(distinctLocal.get(field));
					}
					ready = true;
				}
				return null;
			}

			@Override
			protected void done() {
				if (onDone != null) {
					SwingUtilities.invokeLater(onDone);
				}
			}
		}.execute();
	}

	private EnumMap<EnumXLSColumnHeader, TreeSet<String>> copyLiveCageSpotSnapshot() {
		EnumMap<EnumXLSColumnHeader, TreeSet<String>> out = new EnumMap<EnumXLSColumnHeader, TreeSet<String>>(
				EnumXLSColumnHeader.class);
		synchronized (this) {
			for (Map.Entry<EnumXLSColumnHeader, TreeSet<String>> e : distinctByField.entrySet()) {
				if (aggregatesFromLiveCageOrSpotFiles(e.getKey())) {
					out.put(e.getKey(), new TreeSet<String>(e.getValue()));
				}
			}
		}
		return out;
	}

	private void updateDistinctLocal(EnumMap<EnumXLSColumnHeader, TreeSet<String>> distinctLocal,
			ExperimentProperties props) {
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_EXPT),
				props.getField(EnumXLSColumnHeader.EXP_EXPT));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_ID),
				props.getField(EnumXLSColumnHeader.EXP_ID));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_STIM1),
				props.getField(EnumXLSColumnHeader.EXP_STIM1));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_CONC1),
				props.getField(EnumXLSColumnHeader.EXP_CONC1));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_STRAIN),
				props.getField(EnumXLSColumnHeader.EXP_STRAIN));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_SEX),
				props.getField(EnumXLSColumnHeader.EXP_SEX));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_STIM2),
				props.getField(EnumXLSColumnHeader.EXP_STIM2));
		addIfNotEmpty(distinctLocal.get(EnumXLSColumnHeader.EXP_CONC2),
				props.getField(EnumXLSColumnHeader.EXP_CONC2));
	}

	private void addIfNotEmpty(Set<String> set, String value) {
		if (set == null) {
			return;
		}
		String v = normalizeDistinctValue(value);
		if (v != null) {
			set.add(v);
		}
	}

	private String normalizeDistinctValue(String value) {
		if (value == null) {
			return EMPTY_SENTINEL;
		}
		String v = value.trim();
		return v.isEmpty() ? EMPTY_SENTINEL : v;
	}

	public List<String> getDistinctValues(EnumXLSColumnHeader field) {
		TreeSet<String> set = distinctByField.get(field);
		if (set == null)
			return new ArrayList<String>();
		return new ArrayList<String>(set);
	}

	// Incremental in-memory updates for the current subset
	public synchronized void addValue(EnumXLSColumnHeader field, String value) {
		String v = normalizeDistinctValue(value);
		if (v == null) {
			return;
		}
		TreeSet<String> set = distinctByField.get(field);
		if (set != null)
			set.add(v);
	}

	public synchronized void removeValue(EnumXLSColumnHeader field, String value) {
		String v = normalizeDistinctValue(value);
		if (v == null) {
			return;
		}
		TreeSet<String> set = distinctByField.get(field);
		if (set != null)
			set.remove(v);
	}

	public List<String> getDistinctValuesForExperiments(List<Experiment> experiments, EnumXLSColumnHeader field) {
		TreeSet<String> set = new TreeSet<String>();
		for (Experiment exp : experiments) {
			if (exp == null)
				continue;
			ExperimentProperties props = propertiesByResultsDir.get(exp.getResultsDirectory());
			if (props == null) {
				if (exp instanceof LazyExperiment) {
					LazyExperiment lexp = (LazyExperiment) exp;
					lexp.loadPropertiesIfNeeded();
					props = lexp.getCachedProperties();
				} else {
					exp.loadExperimentDescriptors();
					props = exp.getProperties();
				}
			}
			if (props != null) {
				String value = props.getField(field);
				if (value != null && !value.isEmpty())
					set.add(value);
			}
		}
		return new ArrayList<String>(set);
	}

	public ExperimentProperties getCachedProperties(Experiment exp) {
		if (exp == null)
			return null;
		return propertiesByResultsDir.get(exp.getResultsDirectory());
	}

}
