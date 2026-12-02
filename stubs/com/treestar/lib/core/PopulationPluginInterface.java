package com.treestar.lib.core;

import java.io.File;
import java.util.List;
import javax.swing.Icon;
import com.treestar.lib.xml.SElement;

/** COMPILE-ONLY STUB of the FlowJo v10 plugin API. Not packaged; FlowJo supplies the real class. */
public interface PopulationPluginInterface {
    String getName();
    String getVersion();
    Icon getIcon();
    boolean promptForOptions(SElement fcmlQueryElement, List<String> parameterNames);
    ExportFileTypes useExportFileType();
    List<String> getParameters();
    ExternalAlgorithmResults invokeAlgorithm(SElement fcmlElem, File sampleFile, File outputFolder);
    SElement getElement();
    void setElement(SElement element);
}
