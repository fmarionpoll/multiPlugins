package plugins.fmp.multitools.experiment.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.event.MouseEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeListener;
import javax.vecmath.Vector2d;

import icy.canvas.IcyCanvas;
import icy.canvas.IcyCanvas2D;
import icy.gui.viewer.Viewer;
import icy.gui.viewer.ViewerEvent;
import icy.gui.viewer.ViewerListener;
import icy.image.IcyBufferedImage;
import icy.image.ImageUtil;
import icy.painter.Overlay;
import icy.sequence.DimensionId;
import icy.sequence.Sequence;
import icy.type.point.Point5D;
import plugins.fmp.multitools.canvas2D.Canvas2D_3Transforms;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.ui.host.CorrectDriftHost;
import plugins.fmp.multitools.tools.Logger;
import plugins.fmp.multitools.tools.JComponents.JComboBoxExperimentLazy;
import plugins.fmp.multitools.tools.imageTransform.CanvasImageTransformOptions;
import plugins.fmp.multitools.tools.imageTransform.ImageTransformEnums;
import plugins.fmp.multitools.tools.registration.GaspardRigidRegistration;

/**
 * Manual drift correction: per-frame align with reference, optional batch
 * range.
 */
public class CorrectDriftPanel extends JPanel implements ViewerListener {

	private static final long serialVersionUID = 1L;

	private static final double PIVOT_MARKER_RADIUS = 12.0;

	private static final int MIN_FRAME = 0;
	private static final int MAX_FRAME = 100000;

	private static final String TIP_REF_EQUALS_T = "Set the reference frame to the current T for difference preview and alignment.";
	private static final String TIP_VIEW_T_REF = "Preview the difference between the current frame and the reference (does not modify images until Apply).";
	private static final String TIP_AUTO_CONTRAST = "Stretch T−Ref difference per frame (1–99% per channel, preview only).";
	private static final String TIP_APPLY_TO_T = "Write the current X/Y/rotation offset into the image at this T (destructive for that frame until Restore).";
	private static final String TIP_RESET_OFFSETS = "Clear X/Y/angle spinners for the current preview (does not undo applied transforms).";
	private static final String TIP_SHOW_PIVOT = "Drag the red circle or Shift-click in the camera image to place the rotation pivot.";
	private static final String TIP_RESET_PIVOT = "Clear the manual pivot and use the cage-bounds centroid again.";
	private static final String TIP_APPLY_RANGE = "Apply the current offsets to every frame from Start to end (batch; can take time).";
	private static final String TIP_RESTORE = "Restore original images for the selected range from the drift backup, if available.";

	private final JLabel frameIndexLabel = new JLabel("T");
	private final JSpinner frameIndexSpinner = new JSpinner(new SpinnerNumberModel(0, 0, MAX_FRAME, 1));
	private final JButton setReferenceButton = new JButton("Ref. = T");
	private final JLabel referenceLabel = new JLabel("Ref: (not set)");

	private final JToggleButton viewTransformToggle = new JToggleButton("View T-Ref");
	private final JCheckBox autoContrastCheck = new JCheckBox("Auto contrast");
	private final JButton applyTransformButton = new JButton("Apply to T");

	private final JSpinner xSpinner = new JSpinner(new SpinnerNumberModel(0.0, -2000.0, 2000.0, 0.5));
	private final JSpinner ySpinner = new JSpinner(new SpinnerNumberModel(0.0, -2000.0, 2000.0, 0.5));
	private final JSpinner angleSpinner = new JSpinner(new SpinnerNumberModel(0.0, -10.0, 10.0, 0.05));
	private final JButton resetOffsetsButton = new JButton("Reset");
	private final JCheckBox showPivotMarkerCheck = new JCheckBox("Show pivot");
	private final JButton resetPivotToCagesButton = new JButton("Reset pivot from cages");
	private final JLabel pivotLabel = new JLabel("Pivot: —");

	private final JSpinner rangeStartSpinner = new JSpinner(new SpinnerNumberModel(0, MIN_FRAME, MAX_FRAME, 1));
	private final JSpinner rangeEndSpinner = new JSpinner(new SpinnerNumberModel(0, MIN_FRAME, MAX_FRAME, 1));
	private final JButton applyRangeButton = new JButton("Apply");
	private final JButton restoreButton = new JButton("Restore");

	private JComboBoxExperimentLazy experimentList = new JComboBoxExperimentLazy();

	private Integer referenceFrameIndex = null;

	private Point2D.Double manualPivotOverride = null;

	private boolean syncingFromViewer = false;
	private boolean syncingFromSpinner = false;

	private PivotOverlay pivotOverlay;

	private final class PivotOverlay extends Overlay {
		private final Sequence sequence;
		private Point2D.Double center;
		private Point2D.Double grabOffset;

		PivotOverlay(Sequence sequence, Point2D.Double center) {
			super("Drift rotation pivot", OverlayPriority.TEXT_TOP);
			this.sequence = sequence;
			this.center = center;
		}

		@Override
		public void paint(Graphics2D graphics, Sequence seq, IcyCanvas canvas) {
			if (graphics == null || !(canvas instanceof IcyCanvas2D)) {
				return;
			}
			double r = PIVOT_MARKER_RADIUS;
			Graphics2D g = (Graphics2D) graphics.create();
			try {
				g.setColor(Color.RED);
				g.setStroke(new BasicStroke(2f));
				g.draw(new Ellipse2D.Double(center.x - r, center.y - r, 2 * r, 2 * r));
				g.fill(new Ellipse2D.Double(center.x - 1.5, center.y - 1.5, 3, 3));
			} finally {
				g.dispose();
			}
		}

		@Override
		public void mousePressed(MouseEvent event, Point5D.Double point, IcyCanvas canvas) {
			grabOffset = null;
			if (event.isConsumed() || !SwingUtilities.isLeftMouseButton(event) || point == null
					|| !(canvas instanceof IcyCanvas2D)) {
				return;
			}
			double x = point.getX();
			double y = point.getY();
			if (event.isShiftDown() && x >= 0 && x < sequence.getSizeX() && y >= 0 && y < sequence.getSizeY()) {
				grabOffset = new Point2D.Double();
				movePivot(point);
			} else if (center.distance(x, y) <= PIVOT_MARKER_RADIUS + 2) {
				grabOffset = new Point2D.Double(x - center.x, y - center.y);
			} else {
				return;
			}
			event.consume();
		}

		@Override
		public void mouseDrag(MouseEvent event, Point5D.Double point, IcyCanvas canvas) {
			if (grabOffset != null) {
				event.consume();
				if (point != null) {
					movePivot(point);
				}
			}
		}

		@Override
		public void mouseReleased(MouseEvent event, Point5D.Double point, IcyCanvas canvas) {
			if (grabOffset != null) {
				grabOffset = null;
				event.consume();
			}
		}

		private void movePivot(Point5D.Double point) {
			Experiment exp = getCurrentExperiment();
			if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() != sequence) {
				return;
			}
			int w = sequence.getSizeX();
			int h = sequence.getSizeY();
			double x = Math.max(0, Math.min(w - 1, point.getX() - grabOffset.x));
			double y = Math.max(0, Math.min(h - 1, point.getY() - grabOffset.y));
			manualPivotOverride = new Point2D.Double(x, y);
			if (viewTransformToggle.isSelected()) {
				refreshDifferenceView();
			} else {
				updatePivotLabel(exp, w, h);
			}
		}
	}

	public void init(GridLayout capLayout, CorrectDriftHost host) {
		this.experimentList = host.getExperimentsCombo();
		initializeUI(capLayout);
		defineActionListeners();
	}

	public void resetFrameIndex() {
		manualPivotOverride = null;
		syncPivotMarker();
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}
		Sequence seq = exp.getSeqCamData().getSequence();
		Viewer v = seq.getFirstViewer();
		int t = v != null ? v.getPositionT() : 0;
		updatePivotLabel(exp, seq.getSizeX(), seq.getSizeY());
		syncingFromViewer = true;
		try {
			clampSpinnerToSequence(seq);
			frameIndexSpinner.setValue(clampT(t, seq.getSizeT()));
		} finally {
			syncingFromViewer = false;
		}
	}

	private void initializeUI(GridLayout capLayout) {
		setLayout(capLayout);

		FlowLayout flowlayout = new FlowLayout(FlowLayout.LEFT);
		flowlayout.setVgap(1);

		JPanel refPanel = new JPanel(flowlayout);
		refPanel.add(frameIndexLabel);
		refPanel.add(frameIndexSpinner);
		frameIndexSpinner.setPreferredSize(new Dimension(70, 22));
		refPanel.add(referenceLabel);
		refPanel.add(setReferenceButton);
		refPanel.add(pivotLabel);
		refPanel.add(showPivotMarkerCheck);
		add(refPanel);

		JPanel framePanel = new JPanel(flowlayout);
		framePanel.add(new JLabel("Offset X"));
		framePanel.add(xSpinner);
		xSpinner.setPreferredSize(new Dimension(60, 20));
		framePanel.add(new JLabel("Y"));
		framePanel.add(ySpinner);
		ySpinner.setPreferredSize(new Dimension(60, 20));
		framePanel.add(new JLabel("\u03b8\u00b0"));
		framePanel.add(angleSpinner);
		angleSpinner.setPreferredSize(new Dimension(56, 20));
		framePanel.add(viewTransformToggle);
		framePanel.add(applyTransformButton);
		add(framePanel);

		JPanel frame2Panel = new JPanel(flowlayout);
		frame2Panel.add(resetOffsetsButton);
		frame2Panel.add(resetPivotToCagesButton);
		frame2Panel.add(autoContrastCheck);
		add(frame2Panel);

		JPanel batchPanel = new JPanel(flowlayout);
		batchPanel.add(new JLabel("Start"));
		batchPanel.add(rangeStartSpinner);
		rangeStartSpinner.setPreferredSize(new Dimension(60, 20));
		batchPanel.add(new JLabel("end"));
		batchPanel.add(rangeEndSpinner);
		rangeEndSpinner.setPreferredSize(new Dimension(60, 20));
		batchPanel.add(applyRangeButton);
		batchPanel.add(restoreButton);
		add(batchPanel);
		defineToolTips();
	}

	private void defineToolTips() {
		setReferenceButton.setToolTipText(TIP_REF_EQUALS_T);
		showPivotMarkerCheck.setToolTipText(TIP_SHOW_PIVOT);
		viewTransformToggle.setToolTipText(TIP_VIEW_T_REF);
		applyTransformButton.setToolTipText(TIP_APPLY_TO_T);
		resetOffsetsButton.setToolTipText(TIP_RESET_OFFSETS);
		resetPivotToCagesButton.setToolTipText(TIP_RESET_PIVOT);
		autoContrastCheck.setToolTipText(TIP_AUTO_CONTRAST);
		applyRangeButton.setToolTipText(TIP_APPLY_RANGE);
		restoreButton.setToolTipText(TIP_RESTORE);
	}

	private void defineActionListeners() {
		setReferenceButton.addActionListener(e -> setReferenceFromCurrentFrame());

		viewTransformToggle.addActionListener(e -> refreshDifferenceView());

		autoContrastCheck.addActionListener(e -> refreshDifferenceView());

		frameIndexSpinner.addChangeListener(e -> onImageIndexSpinnerChanged());

		ChangeListener offsetListener = e -> {
			if (viewTransformToggle.isSelected()) {
				refreshDifferenceView();
			}
		};
		xSpinner.addChangeListener(offsetListener);
		ySpinner.addChangeListener(offsetListener);
		angleSpinner.addChangeListener(offsetListener);

		resetOffsetsButton.addActionListener(e -> resetOffsetSpinners());

		showPivotMarkerCheck.addActionListener(e -> syncPivotMarker());

		resetPivotToCagesButton.addActionListener(e -> {
			manualPivotOverride = null;
			Experiment exp = getCurrentExperiment();
			if (exp != null && exp.getSeqCamData() != null && exp.getSeqCamData().getSequence() != null) {
				Sequence seq = exp.getSeqCamData().getSequence();
				updatePivotLabel(exp, seq.getSizeX(), seq.getSizeY());
			} else {
				pivotLabel.setText("Pivot: —");
			}
			syncPivotMarker();
			refreshDifferenceView();
		});

		applyTransformButton.addActionListener(e -> applyTransformCurrentFrame());
		applyRangeButton.addActionListener(e -> applyToRange());
		restoreButton.addActionListener(e -> restoreRange());

		rangeStartSpinner.addChangeListener(e -> ensureRangeOrder());
		rangeEndSpinner.addChangeListener(e -> ensureRangeOrder());
	}

	private void onImageIndexSpinnerChanged() {
		if (syncingFromViewer) {
			return;
		}
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}
		Sequence seq = exp.getSeqCamData().getSequence();
		Viewer v = seq.getFirstViewer();
		if (v == null) {
			return;
		}
		int sizeT = seq.getSizeT();
		int t = clampT((int) frameIndexSpinner.getValue(), sizeT);
		if (t != (int) frameIndexSpinner.getValue()) {
			syncingFromSpinner = true;
			try {
				frameIndexSpinner.setValue(t);
			} finally {
				syncingFromSpinner = false;
			}
		}
		syncingFromSpinner = true;
		try {
			v.setPositionT(t);
		} finally {
			SwingUtilities.invokeLater(() -> syncingFromSpinner = false);
		}
	}

	private void ensureRangeOrder() {
		int s = (int) rangeStartSpinner.getValue();
		int en = (int) rangeEndSpinner.getValue();
		if (en < s) {
			rangeEndSpinner.setValue(s);
		}
	}

	private Experiment getCurrentExperiment() {
		return (Experiment) experimentList.getSelectedItem();
	}

	private Point2D.Double getEffectivePivot(Experiment exp, int imageWidth, int imageHeight) {
		if (manualPivotOverride != null) {
			return manualPivotOverride;
		}
		if (exp == null) {
			double w = Math.max(1, imageWidth);
			double h = Math.max(1, imageHeight);
			return new Point2D.Double(w / 2.0, h / 2.0);
		}
		return exp.getCages().computePlatePivotFromCageBounds(imageWidth, imageHeight);
	}

	private static int clampT(int t, int sizeT) {
		if (sizeT <= 0) {
			return 0;
		}
		if (t < 0) {
			return 0;
		}
		if (t >= sizeT) {
			return sizeT - 1;
		}
		return t;
	}

	private void clampSpinnerToSequence(Sequence seq) {
		int max = Math.max(0, seq.getSizeT() - 1);
		SpinnerNumberModel m = (SpinnerNumberModel) frameIndexSpinner.getModel();
		m.setMaximum(max);
		int min = ((Number) m.getMinimum()).intValue();
		if (min > max) {
			m.setMinimum(0);
		}
	}

	private void setReferenceFromCurrentFrame() {
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}
		Sequence seq = exp.getSeqCamData().getSequence();
		Viewer v = seq.getFirstViewer();
		int t = v != null ? v.getPositionT() : 0;
		IcyBufferedImage img = seq.getImage(t, 0);
		if (img == null) {
			return;
		}

		referenceFrameIndex = t;

		IcyBufferedImage copy = new IcyBufferedImage(img.getWidth(), img.getHeight(), img.getSizeC(),
				img.getDataType_());
		for (int c = 0; c < img.getSizeC(); c++) {
			copy.copyData(img, c, c);
			copy.setDataXY(c, copy.getDataXY(c));
		}
		exp.getSeqCamData().setReferenceImage(copy);
		referenceLabel.setText("Ref: t=" + t);
		updatePivotLabel(exp, img.getWidth(), img.getHeight());

		int n = seq.getSizeT();
		if (n > 0) {
			rangeStartSpinner.setValue(0);
			rangeEndSpinner.setValue(n - 1);
		}

		clampSpinnerToSequence(seq);
		syncingFromViewer = true;
		try {
			frameIndexSpinner.setValue(clampT(t, seq.getSizeT()));
		} finally {
			syncingFromViewer = false;
		}

		refreshDifferenceView();
		syncPivotMarker();
	}

	private void updatePivotLabel(Experiment exp, int imageWidth, int imageHeight) {
		if (exp == null) {
			pivotLabel.setText("Pivot: —");
			return;
		}
		Point2D.Double p = getEffectivePivot(exp, imageWidth, imageHeight);
		if (pivotOverlay != null && !pivotOverlay.center.equals(p)) {
			pivotOverlay.center = p;
			pivotOverlay.painterChanged();
		}
		if (manualPivotOverride != null) {
			pivotLabel.setText(String.format("Manual: (%.1f, %.1f)", p.x, p.y));
		} else {
			pivotLabel.setText(String.format("Pivot: (%.1f, %.1f)", p.x, p.y));
		}
	}

	private void resetOffsetSpinners() {
		xSpinner.setValue(0.0);
		ySpinner.setValue(0.0);
		angleSpinner.setValue(0.0);
	}

	private void removePivotMarker() {
		if (pivotOverlay != null) {
			pivotOverlay.sequence.removeOverlay(pivotOverlay);
			pivotOverlay = null;
		}
	}

	private void syncPivotMarker() {
		removePivotMarker();
		Experiment exp = getCurrentExperiment();
		if (!showPivotMarkerCheck.isSelected() || exp == null || exp.getSeqCamData() == null) {
			return;
		}
		Sequence seq = exp.getSeqCamData().getSequence();
		if (seq != null) {
			pivotOverlay = new PivotOverlay(seq, getEffectivePivot(exp, seq.getSizeX(), seq.getSizeY()));
			seq.addOverlay(pivotOverlay);
		}
	}

	private void refreshDifferenceView() {
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}

		Sequence seq = exp.getSeqCamData().getSequence();
		int iw = seq.getSizeX();
		int ih = seq.getSizeY();
		updatePivotLabel(exp, iw, ih);
		Viewer v = seq.getFirstViewer();
		if (v == null) {
			return;
		}

		if (!(v.getCanvas() instanceof Canvas2D_3Transforms)) {
			Logger.warn("CorrectDriftPanel: viewer canvas is not Canvas2D_3Transforms; difference view unavailable");
			return;
		}

		Canvas2D_3Transforms canvas = (Canvas2D_3Transforms) v.getCanvas();
		CanvasImageTransformOptions options = canvas.getOptionsStep1();

		IcyBufferedImage storedRef = exp.getSeqCamData().getReferenceImage();
		if (!viewTransformToggle.isSelected() || storedRef == null) {
			options.backgroundImage = null;
			options.translateDx = 0;
			options.translateDy = 0;
			options.rotationRadians = 0;
			options.rotatePivotX = 0;
			options.rotatePivotY = 0;
			options.differencePreviewAutoContrast = false;
			canvas.setTransformStep1(ImageTransformEnums.NONE, options);
			return;
		}

		canvas.addTransformStep1(ImageTransformEnums.SHIFT_SUBTRACT_REF);

		double dx = ((Number) xSpinner.getValue()).doubleValue();
		double dy = ((Number) ySpinner.getValue()).doubleValue();
		double angleDeg = ((Number) angleSpinner.getValue()).doubleValue();
		Point2D.Double pivot = getEffectivePivot(exp, iw, ih);

		options.backgroundImage = storedRef;
		options.translateDx = dx;
		options.translateDy = dy;
		options.rotationRadians = Math.toRadians(angleDeg);
		options.rotatePivotX = pivot.x;
		options.rotatePivotY = pivot.y;
		options.differencePreviewAutoContrast = autoContrastCheck.isSelected();
		canvas.setTransformStep1(ImageTransformEnums.SHIFT_SUBTRACT_REF, options);
	}

	private void applyTransformCurrentFrame() {
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
			return;
		}
		String imagesDir = exp.getSeqCamData().getImagesDirectory();
		if (imagesDir == null) {
			return;
		}
		Sequence seq = exp.getSeqCamData().getSequence();
		final int tApply = clampT((int) frameIndexSpinner.getValue(), seq.getSizeT());
		final double dx = ((Number) xSpinner.getValue()).doubleValue();
		final double dy = ((Number) ySpinner.getValue()).doubleValue();
		final double angleDeg = ((Number) angleSpinner.getValue()).doubleValue();
		final Point2D.Double pivotApply = getEffectivePivot(exp, seq.getSizeX(), seq.getSizeY());

		new Thread(() -> {
			try {
				Path originalsDir = Path.of(imagesDir, "original_images");
				Files.createDirectories(originalsDir);
				Path manifest = originalsDir.resolve("backup_manifest.txt");
				try (BufferedWriter out = new BufferedWriter(new FileWriter(manifest.toFile(), true))) {
					applyOneFrameToDisk(exp, tApply, dx, dy, angleDeg, pivotApply.x, pivotApply.y, originalsDir, out);
				}
				final IcyBufferedImage reloaded = reloadFrameFromDisk(exp, tApply);
				SwingUtilities.invokeLater(() -> {
					if (reloaded != null) {
						try {
							seq.beginUpdate();
							seq.setImage(tApply, 0, reloaded);
						} finally {
							seq.endUpdate();
						}
					}
					int sizeT = seq.getSizeT();
					boolean clippedAtBoundary = wouldClipNextFrame(tApply, referenceFrameIndex, sizeT);
					int nextT = computeNextFrameIndex(tApply, referenceFrameIndex, sizeT);
					clampSpinnerToSequence(seq);
					syncingFromViewer = true;
					try {
						frameIndexSpinner.setValue(nextT);
					} finally {
						syncingFromViewer = false;
					}
					Viewer v = seq.getFirstViewer();
					if (v != null) {
						syncingFromSpinner = true;
						try {
							v.setPositionT(nextT);
						} finally {
							syncingFromSpinner = false;
						}
					}
					if (clippedAtBoundary) {
						resetOffsetSpinners();
						viewTransformToggle.setSelected(false);
					}
					refreshDifferenceView();
				});
			} catch (Exception ex) {
				Logger.error("CorrectDriftPanel: apply transform failed: " + ex.getMessage(), ex);
			}
		}, "ManualDriftApplyOne").start();
	}

	private static int computeNextFrameIndex(int t, Integer tRef, int sizeT) {
		if (sizeT <= 0) {
			return 0;
		}
		if (tRef != null) {
			if (tRef > t) {
				return clampT(t - 1, sizeT);
			}
			if (tRef < t) {
				return clampT(t + 1, sizeT);
			}
			return t;
		}
		return clampT(t + 1, sizeT);
	}

	/** True when the post-apply step would go before 0 or past the last frame. */
	private static boolean wouldClipNextFrame(int t, Integer tRef, int sizeT) {
		if (sizeT <= 0) {
			return true;
		}
		int intended;
		if (tRef != null) {
			if (tRef > t) {
				intended = t - 1;
			} else if (tRef < t) {
				intended = t + 1;
			} else {
				return false;
			}
		} else {
			intended = t + 1;
		}
		return intended < 0 || intended >= sizeT;
	}

	private static void applyOneFrameToDisk(Experiment exp, int t, double dx, double dy, double angleDegrees,
			double pivotX, double pivotY, Path originalsDir, BufferedWriter manifestOut) throws Exception {
		String fileName = exp.getSeqCamData().getFileNameFromImageList(t);
		if (fileName == null) {
			return;
		}
		Path src = Path.of(fileName).toAbsolutePath().normalize();
		if (!Files.exists(src)) {
			return;
		}
		Path originalsAbs = originalsDir.toAbsolutePath().normalize();
		Files.createDirectories(originalsAbs);
		Path backup = originalsAbs.resolve(src.getFileName().toString());
		/*
		 * Backup path must differ from the live frame: when the sequence already points
		 * at .../grabs/original_images/Frame.jpg, getImagesDirectory() is
		 * .../original_images and originalsDir is .../original_images/original_images —
		 * but if paths ever normalize to the same file, Files.copy would throw
		 * FileAlreadyExistsException. Also handle TOCTOU / concurrent apply without
		 * failing the transform.
		 */
		if (!src.equals(backup)) {
			if (!Files.exists(backup)) {
				try {
					Files.copy(src, backup, StandardCopyOption.COPY_ATTRIBUTES);
					manifestOut.write(backup.getFileName().toString());
					manifestOut.newLine();
					manifestOut.flush();
				} catch (FileAlreadyExistsException e) {
					// Backup appeared between exists check and copy (e.g. parallel apply) —
					// continue.
				}
			}
		}
		BufferedImage img = ImageUtil.load(src.toFile(), true);
		if (img == null) {
			return;
		}
		IcyBufferedImage icy = IcyBufferedImage.createFrom(img);
		double angleRad = Math.toRadians(angleDegrees);
		icy = GaspardRigidRegistration.applyRotateAboutPivotThenTranslate2D(icy, -1, angleRad, pivotX, pivotY,
				new Vector2d(dx, dy), true);
		ImageUtil.save(ImageUtil.toRGBImage(icy), "jpg", src.toFile());
	}

	private static IcyBufferedImage reloadFrameFromDisk(Experiment exp, int t) {
		String fileName = exp.getSeqCamData().getFileNameFromImageList(t);
		if (fileName == null) {
			return null;
		}
		BufferedImage bi = ImageUtil.load(new File(fileName), true);
		if (bi == null) {
			return null;
		}
		return IcyBufferedImage.createFrom(bi);
	}

	private void applyToRange() {
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null) {
			return;
		}
		String imagesDir = exp.getSeqCamData().getImagesDirectory();
		if (imagesDir == null) {
			return;
		}

		double dx = ((Number) xSpinner.getValue()).doubleValue();
		double dy = ((Number) ySpinner.getValue()).doubleValue();
		double angleDeg = ((Number) angleSpinner.getValue()).doubleValue();
		int start = (int) rangeStartSpinner.getValue();
		int end = (int) rangeEndSpinner.getValue();
		Sequence seq = exp.getSeqCamData().getSequence();
		final Point2D.Double pivotApply = getEffectivePivot(exp, seq.getSizeX(), seq.getSizeY());

		new Thread(() -> {
			try {
				Path originalsDir = Path.of(imagesDir, "original_images");
				Files.createDirectories(originalsDir);
				Path manifest = originalsDir.resolve("backup_manifest.txt");
				try (BufferedWriter out = new BufferedWriter(new FileWriter(manifest.toFile(), true))) {
					for (int t = start; t <= end; t++) {
						applyOneFrameToDisk(exp, t, dx, dy, angleDeg, pivotApply.x, pivotApply.y, originalsDir, out);
					}
				}
			} catch (Exception ex) {
				Logger.error("CorrectDriftPanel: apply range failed: " + ex.getMessage(), ex);
			} finally {
				SwingUtilities.invokeLater(this::refreshDifferenceView);
			}
		}, "ManualDriftApply").start();
	}

	private void restoreRange() {
		Experiment exp = getCurrentExperiment();
		if (exp == null || exp.getSeqCamData() == null) {
			return;
		}
		String imagesDir = exp.getSeqCamData().getImagesDirectory();
		if (imagesDir == null) {
			return;
		}
		int start = (int) rangeStartSpinner.getValue();
		int end = (int) rangeEndSpinner.getValue();

		new Thread(() -> {
			try {
				Path originalsDir = Path.of(imagesDir, "original_images");
				if (!Files.exists(originalsDir)) {
					return;
				}
				for (int t = start; t <= end; t++) {
					String fileName = exp.getSeqCamData().getFileNameFromImageList(t);
					if (fileName == null) {
						continue;
					}
					Path dst = Path.of(fileName);
					Path src = originalsDir.resolve(dst.getFileName().toString());
					if (Files.exists(src)) {
						Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
					}
				}
			} catch (Exception ex) {
				Logger.error("CorrectDriftPanel: restore failed: " + ex.getMessage(), ex);
			} finally {
				SwingUtilities.invokeLater(this::refreshDifferenceView);
			}
		}, "ManualDriftRestore").start();
	}

	@Override
	public void viewerChanged(ViewerEvent event) {
		if ((event.getType() == ViewerEvent.ViewerEventType.POSITION_CHANGED) && (event.getDim() == DimensionId.T)) {
			if (syncingFromSpinner) {
				return;
			}
			Viewer v = event.getSource();
			Sequence seq = v.getSequence();
			if (seq == null) {
				return;
			}
			Experiment exp = getCurrentExperiment();
			if (exp == null || exp.getSeqCamData() == null || exp.getSeqCamData().getSequence() == null) {
				return;
			}
			if (seq.getId() != exp.getSeqCamData().getSequence().getId()) {
				return;
			}
			int t = clampT(v.getPositionT(), seq.getSizeT());
			syncingFromViewer = true;
			try {
				clampSpinnerToSequence(seq);
				frameIndexSpinner.setValue(t);
			} finally {
				syncingFromViewer = false;
			}
			if (viewTransformToggle.isSelected()) {
				refreshDifferenceView();
			}
		}
	}

	@Override
	public void viewerClosed(Viewer viewer) {
		viewer.removeListener(this);
		if (pivotOverlay != null && pivotOverlay.sequence == viewer.getSequence()) {
			removePivotMarker();
		}
	}
}
