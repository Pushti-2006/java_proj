SYNTHETIC LOST AND FOUND: RAW DATASET

This is fictional teaching data, not actual campus reports. Generated using
generate_synthetic_dataset.py, seed 20261128. Run with Python 3.

The CSV contains exactly 10,000 data records (plus a header), in UTF-8 with BOM.
One row is a pair of reports, not one individual report. There are 9,500 base
pairs, 300 added exact duplicates, and 200 added conflicting-label duplicates.
CSV is structurally valid; its cell contents are deliberately dirty. CSV stores
text, so wrong types mean values that violate the intended field schema.

SCHEMA (32 columns)
pair_id: bookkeeping identifier; not a model input.
Each of the following appears with lost_ and found_ prefixes:
report_id: fictional identifier; not a model input.
type: expected LOST for lost side, FOUND for found side.
title, description, location: text, matching the existing app's fields.
category: Phone, Laptop, Wallet, Keys, Bottle, Book, Bag, Earbuds, Watch,
          Glasses, ID Card, Umbrella. Map to the app's taxonomy during integration.
item_date: intended ISO YYYY-MM-DD; dirty records also contain other formats.
image_url: optional; blank normally means no uploaded photo. No images supplied.
brand, model, color, material, identifying_marks: optional proposed extra fields.
estimated_value_inr: intended nonnegative numeric INR value; optional, weak
                     matching evidence. Generated values are illustrative prices.
quantity: intended positive integer; normally 1.
is_match: target, normally 1 (same fictional physical item) or 0 (different).

EXTRA FEATURES
The additional fields exist in the dataset only. No application forms or APIs
have been changed. Brand, model, colour, and identifying marks are useful form
additions to consider. Missing information should remain permissible.

DIRT INCLUDED
Empty cells, whitespace-only cells, several null tokens, incomplete reports,
inconsistent capitalization and categories, typos, mixed and invalid dates,
future dates, text/JSON-like values in numeric or text fields, extreme and
negative numbers, invalid quantities, broken image paths, invalid report types,
unexpected categories, inconsistent/invalid labels, exact duplicates, and
duplicate pairs with conflicting labels. Some pairs have near-identical details
but different physical identities. Not every imperfect value can be repaired.
No corrupted CSV delimiters are included, so ordinary CSV readers can load it.

AUDIT AND CLEANING
lost_found_generation_audit.jsonl records each CSV line's true synthetic label,
group ID, and injected events. It is an audit companion, NEVER a model input.
lost_found_dataset_summary.json records generation counts. Event counts refer
to injection operations on base rows, plus added duplicate operations; some
operations may overwrite earlier dirt or leave the same visible value.

Run python cleaning_data.py to create lost_found_cleaned.csv separately.
Preserve the raw file. Normalize safe formats, flag invalid values, and quarantine
ambiguous or conflicting labels. Do not impute labels from text similarity.
Use the audit only to measure cleaning quality or explicitly restore synthetic
truth in a separately documented experiment; it would not exist for real data.
Do not use IDs, audit truth, pair kind, issue metadata, or duplicate membership
as predictive features. Group duplicates by pair_id before splitting. Each
base pair uses distinct fictional physical items, so audit group_id can also
be used as the split group. Repeated report IDs occur only in added duplicates.

LIMITS
About 40% of base pairs are positive. This is a teaching distribution, not a
measured campus match rate. Positives and negatives share writing templates.
Many negatives share categories, dates, locations, or nearly all item details.
Reports are independently worded, but generated from a finite vocabulary.
Some different items are indistinguishable from their observed descriptions;
no classifier can infer identity perfectly from those reports alone.
Synthetic test scores measure this generator, not real-world reliability.
Evaluate later on independently verified real report pairs before claiming
campus accuracy. The classifier is trained from lost_found_cleaned.csv through
prepare_and_train_matching.py, which compares candidates using cross-validation.

THAPAR LOCATION UPDATE (2026-11-28)
Source: https://loc8tiet.netlify.app/
All populated location cells now use one of the 42 names in thapar_locations.json.
Location references in descriptions were updated consistently for fictional
report pairs, independent of match labels. Missing/invalid location cells are
blank. Report IDs, pair IDs, labels, duplicate groups, and row order are preserved.
The pre-migration raw dataset and generation audit are archived in
dataset_before_thapar_locations. The original generation audit is historical;
its original-value strings refer to the old settings and are not model inputs.
thapar_location_update_report.json records provenance and all location counts.
The generator now uses the same 42-name catalog for future synthetic datasets.
Cleaning canonicalizes supported hostel aliases to directory names and leaves
unrecognized locations missing. Dataset examples are still fictional, even
though the location names come from the supplied campus directory.
