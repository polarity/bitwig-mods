package com.bitwig.mods.sampleclusters;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import javax.swing.WindowConstants;

/** Runs in a separate desktop JVM with no dependencies on Bitwig's widgets. */
public final class SampleFolderDialog {
    private static final HexFormat HEX = HexFormat.of();

    private SampleFolderDialog() {}

    public static void main(String[] args) throws Exception {
        List<String> initial;
        try (var reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            initial = reader.lines().map(line -> new String(HEX.parseHex(line), StandardCharsets.UTF_8)).toList();
        }
        SwingUtilities.invokeLater(() -> show(initial));
    }

    private static void show(List<String> initial) {
        var window = new JFrame("Sample Clusters — Sample Folders");
        window.setDefaultCloseOperation(WindowConstants.EXIT_ON_CLOSE);
        window.setAlwaysOnTop(true);
        var model = new DefaultListModel<String>();
        model.addAll(initial);
        var list = new JList<>(model);
        var scroll = new JScrollPane(list);
        scroll.setPreferredSize(new Dimension(560, 210));
        var add = new JButton("Add Folders…");
        var remove = new JButton("Remove");
        var apply = new JButton("Scan Folders");
        var cancel = new JButton("Cancel");
        remove.setEnabled(false);
        list.addListSelectionListener(event -> remove.setEnabled(!list.isSelectionEmpty()));
        add.addActionListener(event -> addFolders(window, model));
        remove.addActionListener(event -> {
            int[] selected = list.getSelectedIndices();
            for (int i = selected.length - 1; i >= 0; i--) model.remove(selected[i]);
        });
        cancel.addActionListener(event -> window.dispose());
        apply.addActionListener(event -> {
            System.out.println("APPLY");
            for (int i = 0; i < model.size(); i++) {
                System.out.println(HEX.formatHex(model.get(i).getBytes(StandardCharsets.UTF_8)));
            }
            System.out.flush();
            window.dispose();
        });
        var edit = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        edit.add(add);
        edit.add(remove);
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        actions.add(cancel);
        actions.add(apply);
        var body = new JPanel(new BorderLayout(0, 10));
        body.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        body.add(edit, BorderLayout.NORTH);
        body.add(scroll, BorderLayout.CENTER);
        body.add(actions, BorderLayout.SOUTH);
        window.setContentPane(body);
        window.getRootPane().setDefaultButton(apply);
        window.pack();
        window.setLocationRelativeTo(null);
        window.setVisible(true);
    }

    private static void addFolders(JFrame window, DefaultListModel<String> model) {
        var chooser = new JFileChooser();
        chooser.setDialogTitle("Choose Sample Folders");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setMultiSelectionEnabled(true);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showOpenDialog(window) != JFileChooser.APPROVE_OPTION) return;
        for (var folder : chooser.getSelectedFiles()) {
            String path = folder.getAbsolutePath();
            if (!model.contains(path)) model.addElement(path);
        }
    }
}
