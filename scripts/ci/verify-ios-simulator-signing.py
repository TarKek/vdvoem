#!/usr/bin/env python3
"""Check Xcode ad-hoc signing and simulator identity, without reading secrets.

Simulator entitlements are embedded in __TEXT,__entitlements, separately from
the potentially empty codesign entitlement blob. No signing fallback is used.

Apple's access-group rules (application-identifier is the private default):
https://developer.apple.com/documentation/security/sharing-access-to-keychain-items-among-a-collection-of-apps
Simulator application-identifier requirement and ENTITLEMENTS_REQUIRED:
https://developer.apple.com/forums/thread/62847
"""
import pathlib
import plistlib
import re
import struct
import subprocess
import sys


def embedded_entitlements(data):
    if data[:4] in (b"\xca\xfe\xba\xbe", b"\xca\xfe\xba\xbf"):
        wide = data[3] == 0xBF
        for index in range(struct.unpack_from(">I", data, 4)[0]):
            entry = 8 + index * (32 if wide else 20)
            offset, size = struct.unpack_from(">QQ" if wide else ">II", data, entry + 8)
            yield from embedded_entitlements(data[offset:offset + size])
        return
    if data[:4] != b"\xcf\xfa\xed\xfe":
        raise ValueError("Expected a 64-bit simulator Mach-O executable")
    position = 32
    for _ in range(struct.unpack_from("<I", data, 16)[0]):
        command, size = struct.unpack_from("<II", data, position)
        if size < 8:
            raise ValueError("Invalid Mach-O load command")
        if command == 0x19:  # LC_SEGMENT_64
            for index in range(struct.unpack_from("<I", data, position + 64)[0]):
                section = position + 72 + index * 80
                name = data[section:section + 16].rstrip(b"\0")
                segment = data[section + 16:section + 32].rstrip(b"\0")
                if (segment, name) == (b"__TEXT", b"__entitlements"):
                    length, offset = struct.unpack_from("<QI", data, section + 40)
                    yield plistlib.loads(data[offset:offset + length].rstrip(b"\0"))
        position += size


def verify(bundle, derived):
    with (bundle / "Info.plist").open("rb") as source:
        info = plistlib.load(source)
    if info.get("DTPlatformName") != "iphonesimulator":
        raise ValueError("Signing verification is restricted to simulator bundles")
    subprocess.run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", str(bundle)], check=True)
    identity = subprocess.run(["codesign", "-d", "--verbose=2", str(bundle)],
                              check=True, text=True, capture_output=True).stderr
    if "Signature=adhoc" not in identity.splitlines():
        raise ValueError("Expected Xcode ad-hoc simulator signing")
    print(f"bundle={bundle.name}", flush=True)
    for line in identity.splitlines():
        if line.startswith(("Identifier=", "Signature=", "TeamIdentifier=")):
            print(line, flush=True)
    signed = subprocess.run(["codesign", "-d", "--entitlements", ":-", str(bundle)],
                            check=True, capture_output=True).stdout.strip()
    signing_values = plistlib.loads(signed) if signed else {}
    print(f"signature_application_identifier={signing_values.get('application-identifier', '(absent; inspect simulator section)')}", flush=True)
    generated = (derived / "Build/Intermediates.noindex").rglob(f"{bundle.name}-Simulated.xcent")
    generated_values = [plistlib.loads(path.read_bytes()) for path in generated
                        if "Debug-iphonesimulator" in path.parts]
    if not generated_values:
        raise ValueError("Xcode generated simulator entitlements were not found")
    effective = list(embedded_entitlements((bundle / info["CFBundleExecutable"]).read_bytes()))
    if not effective:
        raise ValueError("Missing embedded simulator entitlements; access identity is unavailable")
    for values in effective:
        if values not in generated_values:
            raise ValueError("Embedded entitlements differ from Xcode generated simulator entitlements")
        app_id = values.get("application-identifier", "")
        bundle_id = info["CFBundleIdentifier"]
        if not isinstance(app_id, str) or not re.fullmatch(r"[A-Za-z0-9.-]+", app_id) or not (
                app_id == bundle_id or app_id.endswith("." + bundle_id)):
            raise ValueError("Missing or invalid embedded application-identifier")
        groups = values.get("keychain-access-groups", [])
        if not isinstance(groups, list) or any(not isinstance(group, str) or not group
                                               or "$" in group or "*" in group for group in groups):
            raise ValueError("Invalid explicit access groups")
        print(f"application-identifier={app_id}", flush=True)
        print(f"explicit_access_groups={groups!r}", flush=True)
        print(f"default_access_group={groups[0] if groups else app_id}", flush=True)
    print("simulator_signing=passed (signature and embedded identity; runtime not yet exercised)", flush=True)


if __name__ == "__main__":
    try:
        app, derived = (pathlib.Path(argument) for argument in sys.argv[1:])
        verify(app, derived)
        for extension in sorted(app.rglob("*.appex")):
            verify(extension, derived)
    except (OSError, ValueError, struct.error, subprocess.CalledProcessError) as error:
        sys.exit(f"Simulator signing verification failed: {error}")
