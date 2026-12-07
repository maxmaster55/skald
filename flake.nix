{
  description = "Skald: pinned build toolchain (JDK 17, Android SDK/NDK, Rust + cargo-ndk)";

  inputs = {
    nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";
    rust-overlay = {
      url = "github:oxalica/rust-overlay";
      inputs.nixpkgs.follows = "nixpkgs";
    };
  };

  outputs = { self, nixpkgs, rust-overlay }:
    let
      systems = [ "x86_64-linux" "aarch64-linux" ];
      forAllSystems = f: nixpkgs.lib.genAttrs systems (system: f (import nixpkgs {
        inherit system;
        overlays = [ rust-overlay.overlays.default ];
        # Android SDK packages are unfree; accepting here keeps the shell self-contained.
        config = {
          allowUnfree = true;
          android_sdk.accept_license = true;
        };
      }));

      # Must match what the build asks for: compileSdk (app/build.gradle.kts),
      # AGP 8.11's default build-tools, and the NDK cargo-ndk builds mascot-jni with.
      platformVersion = "36";
      buildToolsVersion = "35.0.0";
      ndkVersion = "27.2.12479018";
    in
    {
      devShells = forAllSystems (pkgs:
        let
          android = pkgs.androidenv.composeAndroidPackages {
            platformVersions = [ platformVersion ];
            buildToolsVersions = [ buildToolsVersion ];
            includeNDK = true;
            ndkVersions = [ ndkVersion ];
            includeEmulator = false;
            includeSystemImages = false;
            includeSources = false;
          };
          sdk = "${android.androidsdk}/libexec/android-sdk";
          # Targets cargoBuildAndroid builds (third_party/material-mascot/mascot/build.gradle.kts).
          rust = pkgs.rust-bin.stable.latest.minimal.override {
            targets = [
              "aarch64-linux-android"
              "armv7-linux-androideabi"
              "x86_64-linux-android"
            ];
          };
          jdk = pkgs.jdk17;
        in
        {
          default = pkgs.mkShell {
            packages = [
              jdk
              android.androidsdk
              rust
              pkgs.cargo-ndk
              pkgs.git
              pkgs.cacert
            ];

            JAVA_HOME = jdk.home;
            ANDROID_HOME = sdk;
            ANDROID_SDK_ROOT = sdk;
            ANDROID_NDK_HOME = "${sdk}/ndk/${ndkVersion}";
            ANDROID_NDK_ROOT = "${sdk}/ndk/${ndkVersion}";
            SSL_CERT_FILE = "${pkgs.cacert}/etc/ssl/certs/ca-bundle.crt";

            # AGP's aapt2 from Maven is a dynamically linked prebuilt that cannot run
            # on NixOS; use the SDK's patched one instead.
            GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildToolsVersion}/aapt2";
          };
        });
    };
}
