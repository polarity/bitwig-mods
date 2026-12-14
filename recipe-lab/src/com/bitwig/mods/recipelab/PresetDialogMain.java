package com.bitwig.mods.recipelab;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Runs only in the standalone desktop JVM; never initialize AWT in Bitwig. */
public final class PresetDialogMain {
    public static void main(String[] args) {
      try { SwingUtilities.invokeAndWait(() -> {
            var window=new JFrame("Recipe Lab / Choose Native FX Preset");
            window.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            window.addWindowListener(new java.awt.event.WindowAdapter(){
                @Override public void windowClosed(java.awt.event.WindowEvent event){System.exit(0);}
            });
            var chooser=new JFileChooser(); chooser.setDialogTitle("Recipe Lab / Choose Native FX Preset");
            chooser.setAcceptAllFileFilterUsed(false); chooser.setFileFilter(new FileNameExtensionFilter("Bitwig FX Preset (*.bwpreset)","bwpreset"));
            if(args.length>0 && !args[0].isBlank()) {
                try {chooser.setSelectedFile(PresetProcess.argumentPath(args[0]).toFile());}
                catch(java.io.IOException failure){throw new IllegalArgumentException("Invalid initial preset path.",failure);}
            }
            chooser.addActionListener(event -> {
                if(JFileChooser.APPROVE_SELECTION.equals(event.getActionCommand()))
                    System.out.println("RECIPE_PRESET="+Base64.getEncoder().encodeToString(chooser.getSelectedFile().getAbsolutePath().getBytes(StandardCharsets.UTF_8)));
                window.dispose();
            });
            window.setContentPane(chooser); window.pack(); window.setLocationRelativeTo(null); window.setVisible(true); window.toFront();
        }); } catch(Exception|LinkageError failure){failure.printStackTrace(System.err);System.exit(1);}
    }
}
