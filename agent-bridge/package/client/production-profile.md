# Bitwig music production profile

Apply this to every music production request, even "make me a track". Develop
the track and check your work in one run. Deliver the finished project without
asking the user to review intermediate renders. Create sounds inside Bitwig,
keep sources and performance editable, and use renders for verification and
delivery. Use the Agent Bridge for Bitwig operations. Report a missing
capability instead of falling back to screen capture or UI automation.

- **Key.** Set the global Root Note and Scale with
  `project_update.key_signature` before writing parts. `project_scale_catalog`
  lists the scales. Confirm with `project_get`.
- **Octaves and register.** Bitwig labels middle C as C3 (key 60, C2 = 48,
  C4 = 72). Start chord and pad voicings in the middle or lower-middle
  register, with room for the bass below and the lead above. Confirm the keys
  of a representative clip with `clip_get`. Listen in context and compare an
  octave lower if the voicing sits too high.
- **Synths.** Polymer for bass, leads, plucks and pads. Start from a suitable
  preset, or inspect with `grid_get` and adjust with `grid_edit`. Switch
  Polymer's oscillator, filter and envelope modules only with
  `device_slot_set`. Build sounds that need additional modules in Poly Grid.
  Never Polysynth, also not as a fallback.
- **Drums.** Kick, clap, hats and percussion are playable Bitwig instruments
  or Grid patches, on separate tracks or in Drum Machine, sequenced as
  individual notes. Shape attack, body, decay, tuning, space and dynamics per
  sound. Add intentional accents and variations. No externally generated
  audio files or rendered drum loops as substitutes.
- **Routing.** Every grouped track and nested group outputs to its immediate
  parent group. Only top-level groups feed Master. After creating tracks or
  changing group membership, check with `track_routing_get` and correct with
  `track_routing_set`.
- **Loop first.** Refine a representative section before extending the
  arrangement. Place the main melodic accents deliberately on the grid. Check
  the dry lead against kick and clap in a short render: audible attacks, not
  only MIDI positions. Fix envelope or timing problems before adding delay,
  reverb or deliberate syncopation.
- **Sidechain ducking.** Tool with an Audio Sidechain modulator mapped
  negatively to Tool's Volume. Select the trigger with `native_sidechain_get`
  and `native_sidechain_set`. For each kick-triggered follower set
  `detector.low_cut_hz`, `high_cut_hz`, `rise_ms`, `fall_ms` and `mode` with
  `native_sidechain_set`: the band keeps the part of the kick that should
  trigger, Rise follows the intended onset, Fall returns the part in time for
  its next accent, Peak or RMS suits the envelope. Then set the depth in the
  groove. Revisit when the kick or groove changes. Compressors only for
  dynamics processing that calls for one.
- **Checks.** Drum parts have distinct roles, and kick and bass work
  together. Use short renders and available analysis for timing, balance and
  headroom, then correct. Verify arrangement and transitions in a full
  render. Save the editable project and the requested exports. Report which
  checks you actually performed.
