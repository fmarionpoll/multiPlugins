package plugins.fmp.multiSPOTS.dlg.define_spots;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableRowSorter;

import icy.gui.viewer.Viewer;
import icy.image.IcyBufferedImage;
import icy.roi.ROI2D;
import icy.sequence.Sequence;
import plugins.fmp.multitools.experiment.Experiment;
import plugins.fmp.multitools.experiment.sequence.SequenceCamData;
import plugins.fmp.multitools.experiment.spot.Spot;
import plugins.fmp.multitools.service.SequenceLoaderService;
import plugins.fmp.multitools.service.SpotCentering;
import plugins.fmp.multitools.service.SpotCenteringSignals;
import plugins.fmp.multitools.service.SpotCentering.Result;
import plugins.kernel.roi.roi2d.ROI2DEllipse;

final class SpotCenteringDialog {
    private static final String TITLE = "Check spot centering";

    private SpotCenteringDialog() { }

    private static JDialog modeless(Component owner, JOptionPane pane, JButton cancel) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(owner), TITLE, Dialog.ModalityType.MODELESS);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.setContentPane(pane);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(), KeyStroke.getKeyStroke("ESCAPE"),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        // JOptionPane's own Escape binding can run before the root pane's binding.
        pane.addPropertyChangeListener(JOptionPane.VALUE_PROPERTY, e -> {
            if (e.getNewValue() != JOptionPane.UNINITIALIZED_VALUE) dialog.dispose();
        });
        cancel.addActionListener(e -> dialog.dispose());
        dialog.pack();
        dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    private static final class Row {
        final Spot spot;
        final ROI2D roi;
        final String name;
        final SpotCentering track;
        SpotCenteringSignals signals;
        final int previousStart, previousX, previousY;
        Result result;
        boolean apply;

        Row(Spot spot) {
            this.spot = spot;
            roi = spot.getRoiDirect();
            name = spot.getName();
            track = new SpotCentering(spot.getBaseBounds());
            previousStart = spot.getShiftStart();
            previousX = spot.getShiftX();
            previousY = spot.getShiftY();
        }

        boolean available() { return result.canApply || result.manual; }

        void move() {
            spot.setCenteringShift(result.start, result.dx, result.dy);
            spot.setMask2DSpot(null);
            if (result.start > 0) return;
            Point2D pos = roi.getPosition2D();
            roi.setPosition2D(new Point2D.Double(pos.getX() + result.dx, pos.getY() + result.dy));
            Rectangle2D b = roi.getBounds2D();
            spot.getProperties().setSpotXCoord((int) Math.round(b.getCenterX()));
            spot.getProperties().setSpotYCoord((int) Math.round(b.getCenterY()));
            // A separately traced physical rim is already in image coordinates.
            spot.setROIMask(null);
        }
    }

    static void open(Component owner, Experiment exp, List<Spot> selected, boolean whole, BooleanSupplier current,
            Consumer<Spot> onSpotSelected) {
        SequenceCamData cam = exp.getSeqCamData();
        Sequence seq = cam.getSequence();
        Viewer viewer = seq.getFirstViewer();
        if (!whole && viewer == null) {
            JOptionPane.showMessageDialog(owner, "Open the camera viewer to choose an image.");
            return;
        }
        int first = whole ? 0 : viewer.getPositionT();
        int count = whole ? cam.getImageLoader().getNTotalFrames() : 1;
        if (count < 1 || first < 0 || (!whole && first >= seq.getSizeT())) {
            JOptionPane.showMessageDialog(owner, "No camera frames available.");
            return;
        }

        List<Row> rows = new ArrayList<>();
        if (selected.isEmpty() && !seq.getSelectedROI2Ds().isEmpty()) {
            JOptionPane.showMessageDialog(owner, "Select spot ellipses or clear the selection to check all spots.");
            return;
        }
        List<Spot> scope = selected.isEmpty() ? exp.getSpots().copySpotListForRead() : selected;
        List<ROI2D> displayed = seq.getROI2Ds();
        for (Spot spot : scope) {
            if (spot == null || spot.isConsumedBeforeRecording() || !(spot.getRoiDirect() instanceof ROI2DEllipse)
                    || spot.getRoiDirect().isReadOnly() || spot.getRoiDirect().getBounds2D().isEmpty()
                    || displayed.stream().noneMatch(r -> r == spot.getRoiDirect())) continue;
            rows.add(new Row(spot));
        }
        if (rows.isEmpty()) {
            JOptionPane.showMessageDialog(owner, "No editable spot ellipses in this selection. Check that the original spot ROIs are displayed.");
            return;
        }
        String scopeLabel = (selected.isEmpty() ? "All spots" : "Selected spots") + "  |  " + rows.size()
                + " ellipses, " + (scope.size() - rows.size()) + " skipped  |  "
                + (whole ? count + " frames" : "T = " + first);
        List<SpotCentering> context = new ArrayList<>();
        if (whole && !selected.isEmpty()) {
            for (Spot spot : exp.getSpots().copySpotListForRead()) {
                if (spot != null && !selected.contains(spot) && !spot.isConsumedBeforeRecording()
                        && spot.getRoiDirect() instanceof ROI2DEllipse && !spot.getRoiDirect().getBounds2D().isEmpty())
                    context.add(new SpotCentering(spot.getBaseBounds()));
            }
        }
        JProgressBar progress = new JProgressBar(0, 100);
        progress.setStringPainted(true);
        JButton cancel = new JButton("Cancel");
        JOptionPane pane = new JOptionPane(new Object[] { scopeLabel, progress }, JOptionPane.PLAIN_MESSAGE,
                JOptionPane.DEFAULT_OPTION, null, new Object[] { cancel }, cancel);
        JDialog dialog = modeless(owner, pane, cancel);
        BooleanSupplier sameCamera = () -> current.getAsBoolean() && exp.getSeqCamData() == cam
                && cam.getSequence() == seq;
        SwingWorker<SpotCentering.Motion, Void> worker = new SwingWorker<SpotCentering.Motion, Void>() {
            @Override
            protected SpotCentering.Motion doInBackground() {
                SequenceLoaderService loader = new SequenceLoaderService();
                int[] rgb = null;
                for (Row row : rows)
                    row.signals = new SpotCenteringSignals(row.track, count,
                            whole ? row.previousStart : 0, row.previousX, row.previousY);
                for (int i = 0; i < count; i++) {
                    if (isCancelled()) return null;
                    int t = first + i;
                    IcyBufferedImage image = readFrame(cam, seq, whole ? loader : null, t);
                    int w = image.getWidth(), h = image.getHeight();
                    if (rgb == null) rgb = new int[w * h];
                    copyRgb(image, 0, 0, w, h, rgb);
                    for (Row row : rows) {
                        row.track.observe(t, w, h, rgb);
                        row.signals.observe(i, w, rgb);
                    }
                    if (i <= SpotCentering.motionWindowEnd(count))
                        for (SpotCentering track : context) track.observe(t, w, h, rgb);
                    setProgress((i + 1) * 100 / count);
                }
                for (Row row : rows) context.add(row.track);
                SpotCentering.Motion motion = SpotCentering.detectMotion(context, count);
                for (Row row : rows) {
                    if (isCancelled()) return null;
                    row.result = row.track.result(motion, row.previousStart, row.previousX, row.previousY);
                }
                return motion;
            }

            @Override
            protected void done() {
                if (!dialog.isDisplayable() || isCancelled()) return;
                dialog.dispose();
                if (!sameCamera.getAsBoolean()) return;
                SpotCentering.Motion motion;
                try {
                    motion = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException e) {
                    JOptionPane.showMessageDialog(owner, e.getCause().toString(), TITLE, JOptionPane.ERROR_MESSAGE);
                    return;
                }
                String label = scopeLabel;
                if (whole) label += motion.start > 0 ? "  |  Stable from T = " + motion.start
                        + " (" + motion.contributors + " spots)" : "  |  No confirmed initial shift";
                rows.sort(Comparator.comparingInt((Row r) -> r.result.canApply ? 0 : r.result.manual ? 1 : 2)
                        .thenComparing(r -> r.name));
                // The camera viewer can open with only the first image loaded.
                boolean useFiles = whole || (seq.getSizeT() == 1 && cam.getImageLoader().getNTotalFrames() > 1);
                int frames = whole ? count : (useFiles ? cam.getImageLoader().getNTotalFrames() : seq.getSizeT());
                Preview preview = new Preview(cam, seq, useFiles, frames, first, sameCamera);
                review(owner, rows, label, preview, () -> applyShifts(owner, exp, seq, rows, sameCamera), row -> {
                    if (sameCamera.getAsBoolean() && exp.getSpots() != null
                            && exp.getSpots().findSpotByName(row.name) == row.spot)
                        onSpotSelected.accept(row.spot);
                });
            }
        };
        worker.addPropertyChangeListener(e -> {
            if ("progress".equals(e.getPropertyName())) progress.setValue((Integer) e.getNewValue());
        });
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                if (!worker.isDone()) worker.cancel(true);
            }
        });
        worker.execute();
        dialog.setVisible(true);
    }

    private static void applyShifts(Component owner, Experiment exp, Sequence seq, List<Row> rows,
            BooleanSupplier sameCamera) {
        if (!sameCamera.getAsBoolean() || exp.getSpots() == null) {
            JOptionPane.showMessageDialog(owner, "The camera experiment changed. Run the check again.");
            return;
        }
        List<ROI2D> live = seq.getROI2Ds();
        for (Row row : rows) {
            if (!row.apply) continue;
            if (row.spot.getRoiDirect() != row.roi || row.roi.isReadOnly() || row.spot.isConsumedBeforeRecording()
                    || live.stream().noneMatch(r -> r == row.roi)
                    || exp.getSpots().findSpotByName(row.name) != row.spot
                    || row.previousStart != row.spot.getShiftStart() || row.previousX != row.spot.getShiftX()
                    || row.previousY != row.spot.getShiftY()
                    || !row.track.bounds.equals(row.spot.getBaseBounds())) {
                JOptionPane.showMessageDialog(owner, "Spot definitions changed. Run the check again.");
                return;
            }
        }
        seq.beginUpdate();
        try {
            for (Row row : rows) if (row.apply) row.move();
            exp.getSpots().syncViewerFrame(seq);
        } finally {
            seq.endUpdate();
        }
    }

    private static IcyBufferedImage readFrame(SequenceCamData cam, Sequence seq, SequenceLoaderService loader, int t) {
        IcyBufferedImage image;
        if (loader == null) {
            image = seq.getImage(t, 0);
        } else {
            String path = cam.getFileNameFromImageList(t);
            image = path == null ? null : loader.imageIORead(path);
        }
        if (image == null || image.getSizeC() < 3 || !(image.getDataXY(0) instanceof byte[]))
            throw new IllegalArgumentException("Expected an RGB8 camera image at T = " + t);
        if (image.getWidth() != seq.getSizeX() || image.getHeight() != seq.getSizeY())
            throw new IllegalArgumentException("Camera dimensions changed at T = " + t);
        return image;
    }

    private static void copyRgb(IcyBufferedImage image, int left, int top, int width, int height, int[] rgb) {
        byte[] red = (byte[]) image.getDataXY(0), green = (byte[]) image.getDataXY(1);
        byte[] blue = (byte[]) image.getDataXY(2);
        int index = 0;
        for (int y = top; y < top + height; y++) {
            int start = y * image.getWidth() + left;
            for (int k = start; k < start + width; k++)
                rgb[index++] = ((red[k] & 255) << 16) | ((green[k] & 255) << 8) | (blue[k] & 255);
        }
    }

    private static void review(Component owner, List<Row> rows, String scope, Preview preview, Runnable onApply,
            Consumer<Row> onSelection) {
        ReviewModel model = new ReviewModel(rows);
        JTable table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        TableRowSorter<ReviewModel> sorter = new TableRowSorter<>(model);
        table.setRowSorter(sorter);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        JCheckBox editor = new JCheckBox();
        editor.setHorizontalAlignment(SwingConstants.CENTER);
        table.getColumnModel().getColumn(0).setCellEditor(new DefaultCellEditor(editor));
        TableCellRenderer checkbox = table.getDefaultRenderer(Boolean.class);
        DefaultTableCellRenderer unavailable = new DefaultTableCellRenderer();
        unavailable.setHorizontalAlignment(SwingConstants.CENTER);
        unavailable.setToolTipText("No usable alternative. See Assessment.");
        table.getColumnModel().getColumn(0).setCellRenderer((view, value, selected, focused, row, col) ->
                view.isCellEditable(row, col)
                        ? checkbox.getTableCellRendererComponent(view, value, selected, focused, row, col)
                        : unavailable.getTableCellRendererComponent(view, "-", selected, focused, row, col));
        table.setPreferredScrollableViewportSize(new Dimension(960, 144));
        table.getColumnModel().getColumn(0).setPreferredWidth(48);
        table.getColumnModel().getColumn(1).setPreferredWidth(150);
        table.getColumnModel().getColumn(2).setPreferredWidth(210);
        table.getColumnModel().getColumn(4).setPreferredWidth(130);
        table.getColumnModel().getColumn(5).setPreferredWidth(150);
        table.getColumnModel().getColumn(6).setPreferredWidth(150);
        long proposals = rows.stream().filter(r -> r.result.canApply).count();
        JCheckBox only = new JCheckBox("Proposed shifts only (" + proposals + ")");
        only.setEnabled(proposals > 0);
        JButton toggle = new JButton("Check selected spot");
        JButton all = new JButton("Check all proposed shifts");
        all.setPreferredSize(all.getPreferredSize());
        all.setEnabled(proposals > 0);
        JButton apply = new JButton("Apply checked shifts");
        JLabel count = new JLabel();
        Runnable refresh = () -> {
            long checked = rows.stream().filter(r -> r.apply).count();
            long manual = rows.stream().filter(r -> r.apply && r.result.manual).count();
            count.setText(checked + " checked (" + manual + " manual)");
            apply.setEnabled(checked > 0);
            all.setText(proposals > 0 && checked - manual == proposals ? "Uncheck proposals" : "Check all proposed shifts");
            int viewIndex = table.getSelectedRow();
            Row row = viewIndex < 0 ? null : rows.get(table.convertRowIndexToModel(viewIndex));
            toggle.setEnabled(row != null && row.available());
            toggle.setText(row != null && row.apply ? "Uncheck selected spot" : "Check selected spot");
        };
        model.addTableModelListener(e -> refresh.run());
        all.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            model.setAll(rows.stream().anyMatch(r -> r.result.canApply && !r.apply));
        });
        toggle.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            int viewIndex = table.getSelectedRow();
            if (viewIndex < 0) return;
            int i = table.convertRowIndexToModel(viewIndex);
            model.setValueAt(!rows.get(i).apply, i, 0);
        });
        only.addActionListener(e -> {
            if (table.isEditing()) table.getCellEditor().stopCellEditing();
            sorter.setRowFilter(only.isSelected() ? new RowFilter<ReviewModel, Integer>() {
                @Override public boolean include(Entry<? extends ReviewModel, ? extends Integer> entry) {
                    return rows.get(entry.getIdentifier()).result.canApply;
                }
            } : null);
            if (table.getSelectedRow() < 0 && table.getRowCount() > 0) table.setRowSelectionInterval(0, 0);
            if (table.getSelectedRow() >= 0)
                table.scrollRectToVisible(table.getCellRect(table.getSelectedRow(), 0, true));
            refresh.run();
        });
        Runnable syncSelection = () -> {
            int selected = table.getSelectedRow();
            Row row = selected < 0 ? null : rows.get(table.convertRowIndexToModel(selected));
            preview.select(row);
            if (row != null) onSelection.accept(row);
        };
        table.getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            refresh.run();
            syncSelection.run();
        });
        // A chart may have opened or changed spots since the current row was selected.
        table.addMouseListener(new MouseAdapter() {
            @Override public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && table.rowAtPoint(e.getPoint()) == table.getSelectedRow())
                    syncSelection.run();
            }
        });
        table.setRowSelectionInterval(0, 0);
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        JPanel header = new JPanel(new BorderLayout());
        header.add(new JLabel("<html>" + scope + "<br>Scores show the 5th percentile (minimum). "
                + "Manual alternatives require individual review. AlongT keeps the original ROI before the stated frame.<br>"
                + "White = ROI, yellow = strip, blue = footprint, green = background ring, pink = additional material.</html>"),
                BorderLayout.NORTH);
        JPanel actions = new JPanel();
        actions.add(only);
        actions.add(all);
        actions.add(toggle);
        actions.add(count);
        actions.add(preview.regions);
        header.add(actions, BorderLayout.SOUTH);
        panel.add(header, BorderLayout.NORTH);
        panel.add(new JScrollPane(table), BorderLayout.CENTER);
        panel.add(preview.panel, BorderLayout.SOUTH);
        JButton cancel = new JButton("Cancel");
        JOptionPane pane = new JOptionPane(panel, JOptionPane.PLAIN_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[] { apply, cancel }, cancel);
        JDialog dialog = modeless(owner, pane, cancel);
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent e) {
                preview.close();
            }
        });
        apply.addActionListener(e -> {
            if (table.isEditing() && !table.getCellEditor().stopCellEditing()) return;
            if (rows.stream().noneMatch(r -> r.apply) || !confirmShifts(dialog, rows)) return;
            dialog.dispose();
            onApply.run();
        });
        refresh.run();
        dialog.setResizable(true);
        java.awt.Rectangle screen = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        if (dialog.getHeight() > screen.height) {
            dialog.setSize(dialog.getWidth(), screen.height);
            dialog.setLocationRelativeTo(owner);
        }
        dialog.setVisible(true);
    }

    private static boolean confirmShifts(Component owner, List<Row> rows) {
        long checked = rows.stream().filter(r -> r.apply).count();
        long phased = rows.stream().filter(r -> r.apply && r.result.start > 0).count();
        long manual = rows.stream().filter(r -> r.apply && r.result.manual).count();
        long replace = rows.stream().filter(r -> r.apply && r.previousStart > 0).count();
        return JOptionPane.showConfirmDialog(owner, "Apply " + checked + " corrections? " + phased
                + " AlongT, " + (checked - phased) + " for the entire recording.\n"
                + (manual > 0 ? "Warning: " + manual + " manual alternatives failed automatic checks.\n" : "")
                + (replace > 0 ? "This replaces " + replace + " existing AlongT corrections.\n" : "")
                + "Save the spot definitions and recalculate affected measurements and kymographs afterwards.",
                TITLE, JOptionPane.OK_CANCEL_OPTION) == JOptionPane.OK_OPTION;
    }

    private static final class Preview {
        final JPanel panel = new JPanel(new BorderLayout());
        private final JLabel before = new JLabel(), after = new JLabel(), plot = new JLabel();
        private final JLabel time = new JLabel();
        private final JScrollBar bar;
        private final JButton reset = new JButton("Initial frame");
        private final JButton transition = new JButton("Go to shift");
        private final JCheckBox regions = new JCheckBox("Show regions", true);
        private final SequenceCamData cam;
        private final Sequence seq;
        private final SequenceLoaderService loader;
        private final int first;
        private final BooleanSupplier sameCamera;
        private final Timer delay = new Timer(60, e -> load());
        private SwingWorker<BufferedImage, Void> worker;
        private Row row;

        Preview(SequenceCamData cam, Sequence seq, boolean useFiles, int frames, int first,
                BooleanSupplier sameCamera) {
            this.cam = cam;
            this.seq = seq;
            this.sameCamera = sameCamera;
            this.first = first;
            loader = useFiles ? new SequenceLoaderService() : null;
            delay.setRepeats(false);
            bar = new JScrollBar(JScrollBar.HORIZONTAL, first, 1, 0, frames);
            bar.setUnitIncrement(1);
            bar.setBlockIncrement(10);
            bar.addAdjustmentListener(e -> update());
            regions.addActionListener(e -> update());
            reset.addActionListener(e -> bar.setValue(row.result.frame));
            transition.addActionListener(e -> bar.setValue(shiftFrame()));
            JPanel controls = new JPanel(new BorderLayout(8, 0));
            time.setPreferredSize(new JLabel("T = " + frames + " / " + frames).getPreferredSize());
            controls.add(time, BorderLayout.WEST);
            controls.add(bar, BorderLayout.CENTER);
            JPanel navigation = new JPanel(new java.awt.GridLayout(1, 2, 4, 0));
            navigation.add(transition);
            navigation.add(reset);
            controls.add(navigation, BorderLayout.EAST);
            JPanel pictures = new JPanel();
            pictures.add(before);
            pictures.add(after);
            pictures.setPreferredSize(new Dimension(740, 202));
            panel.add(pictures, BorderLayout.NORTH);
            panel.add(controls, BorderLayout.CENTER);
            panel.add(plot, BorderLayout.SOUTH);
        }

        void select(Row selected) {
            if (row == selected) return;
            row = selected;
            int t = row == null || row.result.image == null ? first : row.result.frame;
            if (bar.getValue() == t) update();
            else bar.setValue(t);
        }

        private int shiftFrame() {
            if (row == null) return 0;
            return row.available() && row.result.start > 0 ? row.result.start : row.previousStart;
        }

        private void update() {
            int t = bar.getValue();
            boolean available = row != null && row.result.image != null;
            bar.setEnabled(available && bar.getMaximum() > 1);
            reset.setEnabled(available && t != row.result.frame);
            time.setText("T = " + t + " / " + (bar.getMaximum() - 1));
            int shift = shiftFrame();
            transition.setEnabled(available && shift > 0 && shift < bar.getMaximum() && shift != t);
            transition.setText(shift > 0 ? "Shift T = " + shift : "Go to shift");
            plot.setIcon(row != null && row.result.total > 1 ? trajectory(row, t, shift) : null);
            before.setIcon(null);
            after.setIcon(null);
            after.setText(row == null || row.available() ? "" : row.result.status);
            if (!available) {
                delay.stop();
                before.setText(row == null ? "Select a spot" : "Outside search area");
            } else if (t == row.result.frame) {
                delay.stop();
                showCrop(row.result.image);
            } else {
                before.setText("Loading...");
                delay.start();
            }
        }

        private void showCrop(BufferedImage crop) {
            int t = bar.getValue();
            boolean shifted = row.previousStart > 0 && t >= row.previousStart;
            before.setIcon(icon(row, crop, t, shifted ? row.previousX : 0, shifted ? row.previousY : 0, regions.isSelected()));
            before.setText(shifted ? "Current AlongT" : "Current");
            if (row.available()) {
                boolean active = t >= row.result.start;
                after.setIcon(icon(row, crop, t, active ? row.result.dx : 0, active ? row.result.dy : 0, regions.isSelected()));
                after.setText(!active ? "Unchanged until T = " + row.result.start
                        : row.result.manual ? "Manual alternative" : "Proposed");
            }
        }

        private void load() {
            // Keep at most one camera read in flight while dragging the scrollbar.
            if (worker != null || row == null) return;
            if (!sameCamera.getAsBoolean()) {
                before.setText("Camera changed. Run the check again.");
                return;
            }
            Row requested = row;
            int t = bar.getValue();
            worker = new SwingWorker<BufferedImage, Void>() {
                @Override protected BufferedImage doInBackground() {
                    IcyBufferedImage image = readFrame(cam, seq, loader, t);
                    SpotCentering track = requested.track;
                    int size = track.size;
                    int[] rgb = new int[size * size];
                    copyRgb(image, track.left, track.top, size, size, rgb);
                    BufferedImage crop = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
                    crop.setRGB(0, 0, size, size, rgb, 0, size);
                    return crop;
                }

                @Override protected void done() {
                    worker = null;
                    if (isCancelled() || row == null) return;
                    if (!sameCamera.getAsBoolean()) {
                        before.setText("Camera changed. Run the check again.");
                        return;
                    }
                    if (row != requested || t != bar.getValue()) {
                        if (row.result.image != null && bar.getValue() != row.result.frame && !delay.isRunning())
                            load();
                        return;
                    }
                    delay.stop();
                    try {
                        showCrop(get());
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (ExecutionException e) {
                        before.setText("Frame unavailable at T = " + t);
                    }
                }
            };
            worker.execute();
        }

        void close() {
            delay.stop();
            row = null;
            if (worker != null) worker.cancel(true);
        }
    }

    private static final Color EXTRA = new Color(200, 0, 115);
    private static final Color EXTRA_X = new Color(0, 130, 110);

    private static ImageIcon trajectory(Row row, int currentT, int shift) {
        SpotCentering track = row.track;
        double[] x = track.offsets(true), y = track.offsets(false);
        double[] extraX = track.additionalOffsets(true), extraY = track.additionalOffsets(false);
        double[] extraArea = track.additionalAreas();
        int limit = 2;
        for (int i = 0; i < x.length; i++) {
            if (Double.isFinite(x[i]))
                limit = Math.max(limit, (int) Math.ceil(Math.max(Math.abs(x[i]), Math.abs(y[i]))));
            if (Double.isFinite(extraX[i]))
                limit = Math.max(limit, (int) Math.ceil(Math.max(Math.abs(extraX[i]), Math.abs(extraY[i]))));
        }
        double[] area = track.areas();
        int peak = 1;
        for (double value : area) if (Double.isFinite(value)) peak = Math.max(peak, (int) value);
        for (double value : extraArea) if (Double.isFinite(value)) peak = Math.max(peak, (int) value);
        BufferedImage plot = new BufferedImage(740, 264, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = plot.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, plot.getWidth(), plot.getHeight());
            drawSignals(g, row.signals, currentT);
            g.setColor(Color.DARK_GRAY);
            g.drawString("Centroid (min " + SpotCentering.MIN_AREA + " px)", 8, 15);
            if (track.disappearanceFrame() >= 0)
                g.drawString("Loss confirmed T = " + track.disappearanceFrame(), 235, 259);
            g.setColor(EXTRA_X);
            g.drawString("Additional X", 510, 15);
            g.setColor(EXTRA);
            g.drawString("Additional Y", 620, 15);
            g.setColor(Color.DARK_GRAY);
            g.drawString("+" + limit, 8, 35);
            g.drawString("0", 8, 61);
            g.drawString("-" + limit, 8, 89);
            g.drawString("T = 0", 36, 259);
            g.drawString("T = " + (x.length - 1), 650, 259);
            g.drawString(Integer.toString(peak), 4, 115);
            g.drawString("0", 8, 149);
            g.drawString("Area gaps = unreliable frame", 500, 101);
            g.setColor(Color.LIGHT_GRAY);
            g.drawLine(36, 57, 724, 57);
            g.drawLine(36, 145, 724, 145);
            if (shift > 0 && shift < x.length) {
                int boundary = 36 + (int) Math.round(688.0 * shift / (x.length - 1));
                g.setColor(new Color(0, 130, 70));
                g.drawLine(boundary, 24, boundary, 145);
                g.drawLine(boundary, 171, boundary, 242);
                g.drawString("Shift T = " + shift, 370, 15);
            }
            int cursor = 36 + (int) Math.round(688.0 * currentT / (x.length - 1));
            g.setColor(Color.GRAY);
            g.drawLine(cursor, 24, cursor, 145);
            g.drawLine(cursor, 171, cursor, 242);
            for (double[] values : new double[][] { x, y, area, extraX, extraY, extraArea }) {
                boolean isArea = values == area || values == extraArea;
                if (isArea) {
                    boolean original = values == area;
                    g.setColor(original ? new Color(108, 48, 148) : EXTRA);
                    String reading = Double.isFinite(values[currentT]) ? (int) values[currentT] + " px"
                            : original || !Double.isFinite(area[currentT]) ? "unavailable" : "none";
                    g.drawString((original ? "Original area  " : "Additional area  ") + reading, original ? 36 : 260, 101);
                } else if (values == extraX || values == extraY) {
                    g.setColor(values == extraX ? EXTRA_X : EXTRA);
                } else {
                    g.setColor(values == x ? new Color(0, 94, 151) : new Color(183, 65, 0));
                    g.drawString(values == x ? "X (right)" : "Y (down)", values == x ? 175 : 265, 15);
                }
                int lastX = -1, lastY = 0;
                for (int t = 0; t < values.length; t++) {
                    if (!Double.isFinite(values[t])) {
                        lastX = -1;
                        continue;
                    }
                    int px = 36 + (int) Math.round(688.0 * t / (values.length - 1));
                    int py = isArea ? 145 - (int) Math.round(36 * values[t] / peak)
                            : 57 - (int) Math.round(28 * values[t] / limit);
                    if (lastX >= 0) g.drawLine(lastX, lastY, px, py);
                    else g.fillRect(px, py, 2, 2);
                    lastX = px;
                    lastY = py;
                }
            }
        } finally {
            g.dispose();
        }
        return new ImageIcon(plot);
    }

    private static void drawSignals(Graphics2D g, SpotCenteringSignals signals, int t) {
        double[] grey = signals.greyPercent(), rgb = signals.rgbPercent();
        double low = 0, high = 100;
        for (double[] series : new double[][] { grey, rgb })
            for (double v : series) if (Double.isFinite(v)) {
                low = Math.min(low, v);
                high = Math.max(high, v);
            }
        double scale = 68 / (high - low);
        for (int level : new int[] { 0, 100 }) {
            int y = 241 - (int) Math.round((level - low) * scale);
            g.setColor(Color.LIGHT_GRAY);
            g.drawLine(36, y, 724, y);
            g.setColor(Color.DARK_GRAY);
            g.drawString(level + "%", 2, y + 4);
        }
        g.drawString("Optical contrast relative to opening", 36, 163);
        for (double[] series : new double[][] { grey, rgb }) {
            boolean isGrey = series == grey;
            g.setColor(isGrey ? Color.DARK_GRAY : new Color(0, 92, 207));
            String value = Double.isFinite(series[t]) ? Math.round(series[t]) + "%" : "unavailable";
            g.drawString((isGrey ? "Grey  " : "RGB  ") + value, isGrey ? 310 : 525, 163);
            int lastX = -1, lastY = 0;
            for (int i = 0; i < series.length; i++) {
                if (!Double.isFinite(series[i])) {
                    lastX = -1;
                    continue;
                }
                int x = 36 + (int) Math.round(688.0 * i / (series.length - 1));
                int y = 241 - (int) Math.round((series[i] - low) * scale);
                if (lastX >= 0) g.drawLine(lastX, lastY, x, y);
                else g.fillRect(x, y, 2, 2);
                lastX = x;
                lastY = y;
            }
        }
    }

    private static void outline(Graphics2D g, BitSet mask, int size, double scale, Color color) {
        g.setColor(color);
        for (int p = mask.nextSetBit(0); p >= 0; p = mask.nextSetBit(p + 1)) {
            int x = p % size, y = p / size;
            int l = (int) Math.round(x * scale), r = (int) Math.round((x + 1) * scale);
            int top = (int) Math.round(y * scale), bottom = (int) Math.round((y + 1) * scale);
            if (x == 0 || !mask.get(p - 1)) g.drawLine(l, top, l, bottom);
            if (x == size - 1 || !mask.get(p + 1)) g.drawLine(r, top, r, bottom);
            if (y == 0 || !mask.get(p - size)) g.drawLine(l, top, r, top);
            if (!mask.get(p + size)) g.drawLine(l, bottom, r, bottom);
        }
    }

    private static ImageIcon icon(Row row, BufferedImage crop, int frame, int dx, int dy, boolean regions) {
        int side = 192;
        BufferedImage image = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.drawImage(crop, 0, 0, side, side, null);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Rectangle2D b = row.track.bounds;
            double scale = (double) side / crop.getWidth();
            BitSet extra = row.track.additionalPixels(frame);
            g.setColor(new Color(255, 0, 145, 110));
            for (int p = extra.nextSetBit(0); p >= 0; p = extra.nextSetBit(p + 1))
                g.fill(new Rectangle2D.Double(p % row.track.size * scale, p / row.track.size * scale, scale, scale));
            if (regions) {
                outline(g, row.signals.background(frame), row.track.size, scale, new Color(45, 237, 96));
                outline(g, row.signals.footprint(frame), row.track.size, scale, new Color(35, 155, 255));
            }
            double x = b.getX() - row.track.left + dx;
            double y = b.getY() - row.track.top + dy;
            g.setColor(Color.WHITE);
            g.draw(new Ellipse2D.Double(x * scale, y * scale, b.getWidth() * scale, b.getHeight() * scale));
            g.setColor(Color.YELLOW);
            int center = (int) Math.round(x + b.getWidth() / 2);
            for (int edge : new int[] { center - 3, center + 4 }) {
                int px = (int) Math.round(edge * scale);
                g.drawLine(px, (int) (y * scale), px, (int) ((y + b.getHeight()) * scale));
            }
        } finally {
            g.dispose();
        }
        return new ImageIcon(image);
    }

    private static final class ReviewModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private final String[] columns = { "Apply", "Spot", "Assessment", "Usable", "Shift x, y (px)", "ROI", "Strip" };
        private final List<Row> rows;

        ReviewModel(List<Row> rows) { this.rows = rows; }
        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int col) { return columns[col]; }
        @Override public Class<?> getColumnClass(int col) { return col == 0 ? Boolean.class : String.class; }
        @Override public boolean isCellEditable(int i, int col) { return col == 0 && rows.get(i).available(); }

        void setAll(boolean checked) {
            for (Row row : rows) if (row.result.canApply) row.apply = checked;
            fireTableRowsUpdated(0, rows.size() - 1);
        }

        @Override public void setValueAt(Object value, int i, int col) {
            if (isCellEditable(i, col)) {
                rows.get(i).apply = Boolean.TRUE.equals(value);
                fireTableCellUpdated(i, col);
            }
        }

        @Override public Object getValueAt(int i, int col) {
            Row row = rows.get(i);
            Result r = row.result;
            switch (col) {
            case 0: return row.apply;
            case 1: return row.name;
            case 2: return r.manual ? "Manual: " + r.status : r.status;
            case 3: return r.usable + "/" + r.total;
            case 4:
                if (row.available()) return r.dx + ", " + r.dy + (r.start > 0 ? " @ T=" + r.start : "");
                return row.previousStart > 0 ? row.previousX + ", " + row.previousY + " @ T=" + row.previousStart : "-";
            case 5: return percent(r.coverage, r.minCoverage, r.shiftedCoverage, r.minShiftedCoverage, row.available());
            default: return percent(r.strip, r.minStrip, r.shiftedStrip, r.minShiftedStrip, row.available());
            }
        }

        private String percent(double initial, double min, double shifted, double shiftedMin, boolean proposed) {
            if (!Double.isFinite(initial)) return "-";
            return Math.round(100 * initial) + "% (" + Math.round(100 * min) + ")"
                    + (proposed ? " -> " + Math.round(100 * shifted) + "% (" + Math.round(100 * shiftedMin) + ")" : "");
        }
    }
}
