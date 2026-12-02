package plugins.fmp.multiSPOTS.dlg.fractions;

import static org.junit.Assert.*;
import java.awt.Component;
import java.awt.Container;
import java.util.*;
import javax.swing.*;
import org.junit.Test;
import plugins.fmp.multitools.experiment.spot.secondary.SpotSecondaryMeasurements.*;

/** Replacement workflow contract; native chart/camera interaction is verified in Eclipse. */
public class CalculateSpotFractionsPanelTest {
    @Test public void calculationAndDisplaySourcesAreIndependentAndSupportMoreThanTwoInputs() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            _DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
            panel.calculationInputs.setSelectedIndices(new int[] {0, 1, 3});
            panel.evidenceInputs.setSelectedIndex(2);
            assertEquals(3, panel.calculationInputs.getSelectedValuesList().size());
            assertEquals(1, panel.evidenceInputs.getSelectedValuesList().size());
            assertFalse(panel.calculationInputs.getSelectedValuesList().contains(panel.evidenceInputs.getSelectedValue()));
            panel.calculationInputs.setSelectedIndex(0);
            assertEquals(1, panel.calculationInputs.getSelectedValuesList().size());
        });
    }
    @Test public void workflowHasNoChartsOrLoadSaveTabsAndCannotSaveBeforeCalculation() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            _DlgCalculateFractions_ panel = new _DlgCalculateFractions_();
            assertFalse(panel.save.isEnabled()); assertFalse(panel.inspect.isEnabled());
            assertEquals("1. Calculate", panel.calculate.getText()); assertEquals("2. Review selected", panel.inspect.getText());
            assertEquals("3. Save", panel.save.getText()); assertFalse(containsTabs(panel));
            assertEquals(Arrays.asList("Required", "Optional", "All spots"), Arrays.asList(
                    panel.reviewFilter.getItemAt(0), panel.reviewFilter.getItemAt(1), panel.reviewFilter.getItemAt(2)));
            assertTrue(_DlgCalculateFractions_.decisionLabel(DecisionKind.KEEP_UNKNOWN).contains("unknown"));
        });
    }
    private boolean containsTabs(Container parent) {
        for (Component child : parent.getComponents()) if (child instanceof JTabbedPane
                || child instanceof Container && containsTabs((Container) child)) return true;
        return false;
    }
}
