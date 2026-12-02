# License injection point

The platform build scripts install the FFmpeg and x264 GPL texts plus the exact
configure flags, source revisions, and checksums into this directory.
The corresponding source archives are kept under `third_party/sources` and
must be published beside every installer containing these binaries.

