"""Render a scientific benchmark figure from compare_sononym.py's reviewed JSON.

Optional dependency: matplotlib. Output contains aggregate counts only.
"""

import argparse
import json

import matplotlib
matplotlib.use("Agg")
import matplotlib.pyplot as plt


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("comparison")
    parser.add_argument("output")
    args = parser.parse_args()
    with open(args.comparison, encoding="utf-8") as stream:
        data = json.load(stream)
    categories = sorted(data["categories"], key=lambda row: row["agreement_rate"], reverse=True)
    correct, unknown, different, labels = [], [], [], []
    for row in categories:
        count = row["sononym_count"]
        missing = sum(cell["count"] for cell in data["confusion"]
                      if cell["sononym"] == row["category"] and cell["clusters"] == "OTHER")
        correct.append(100 * row["agreement"] / count)
        unknown.append(100 * missing / count)
        different.append(100 * (count - row["agreement"] - missing) / count)
        labels.append(f"{row['category'].title()}  (n={count:,})")
    plt.rcParams.update({"font.family": "DejaVu Sans", "font.size": 11,
                         "text.color": "#d8dfe5", "axes.labelcolor": "#d8dfe5",
                         "xtick.color": "#a9b5be", "ytick.color": "#d8dfe5"})
    fig, axis = plt.subplots(figsize=(11, 6.7), facecolor="#151c23")
    axis.set_facecolor("#151c23")
    y = range(len(labels))
    axis.barh(y, correct, color="#71b7a3", label="Same category")
    axis.barh(y, unknown, left=correct, color="#596975", label="Other / no confident category")
    axis.barh(y, different, left=[a+b for a, b in zip(correct, unknown)],
              color="#c08e78", label="Different category")
    for i, value in enumerate(correct):
        axis.text(101.5, i, f"{value:.1f}%", va="center", ha="left", fontsize=10)
    axis.set(yticks=list(y), yticklabels=labels, xlim=(0, 112), xticks=[0, 25, 50, 75, 100],
             xlabel="Share of samples in the mapped Sononym category (%)")
    axis.invert_yaxis()
    axis.spines[["top", "right", "left"]].set_visible(False)
    axis.spines["bottom"].set_color("#596975")
    axis.tick_params(axis="y", length=0)
    axis.set_title("Sample Clusters vs Sononym: most missing matches are abstentions",
                   loc="left", color="#edf3f7", fontsize=15, pad=23)
    axis.legend(loc="lower center", bbox_to_anchor=(0.45, -0.26), ncols=3, frameon=False, fontsize=9)
    fig.text(.025, .025, "SampleCollections · 2026-12-01 · 69,561 matched files · both primary One-shot\n"
             "Mapped taxonomies; Sononym predictions are a reference, not human-verified ground truth.",
             color="#a9b5be", fontsize=9)
    fig.subplots_adjust(left=.245, right=.95, top=.88, bottom=.23)
    fig.savefig(args.output, dpi=160, facecolor=fig.get_facecolor())
    plt.close(fig)


if __name__ == "__main__":
    main()
