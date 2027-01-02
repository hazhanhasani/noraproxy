"""Public Android predecessor identities for the no-reinstall stable release gate."""
from dataclasses import dataclass
import re


_VERSION = re.compile(r"(?:0|[1-9][0-9]{0,2})(?:\.(?:0|[1-9][0-9]{0,2})){2}")
FULL_ABIS = frozenset({"arm64-v8a", "armeabi-v7a", "x86", "x86_64"})
LITE_ABIS = frozenset({"x86_64"})


@dataclass(frozen=True)
class Lane:
    version: str
    version_code: int
    sha256: str
    full: bool

    @property
    def filename(self):
        return self.candidate_name(self.version)

    @property
    def abis(self):
        return FULL_ABIS if self.full else LITE_ABIS

    def candidate_name(self, version):
        return (f"NoraProxy-{version}.apk" if self.full else
                f"NoraLite-{version}-x86_64.apk")

    def proof_identity(self):
        return {"tag": f"v{self.version}", "version_code": self.version_code,
                "apk": self.filename, "sha256": self.sha256}


def predecessor_lanes(version: str) -> tuple[Lane, ...]:
    if version == "0.4.3-beta.1":
        return (
            Lane("0.4.2", 4000268, "bef6ba9df5c10503c711155e45df12866ff3686c0a8d0df1eb6bf3133e3b4d94", True),
            Lane("0.4.2", 4000268, "8a099b6e4425dd87ad63e04f4ceb9c4f319ab0825b0420ccf5677480ee3f50b4", False),
            *predecessor_lanes("0.4.2")[2:],
        )
    if version == "0.4.2":
        return (
            *predecessor_lanes("0.4.2-beta.1")[:2],
            Lane("0.4.2-beta.1", 4000267, "fa03b9c0ac820fcc1bd0067d7e3115078cfea6e6c927ea0fd6ea2432471e4da6", True),
            Lane("0.4.2-beta.1", 4000267, "ed89e66c6020c96a648bfcfb555d1367ed0e4c884e0aeff74dfe04498238b76c", False),
        )
    if version == "0.4.2-beta.1":
        return (
            Lane("0.4.1", 4000266, "e716932a0db198dc9a2f280360bcc926fafc7ecfbb8b165a9c6d1b46e8dc4439", True),
            Lane("0.4.1", 4000266, "068a926a55d63f499e07c73900e3935c91d9a77682302154e766c938ea2c1ed4", False),
            *predecessor_lanes("0.4.1")[2:],
        )
    if version == "0.4.1":
        return (
            *predecessor_lanes("0.4.1-beta.3")[:2],
            Lane("0.4.1-beta.3", 4000265, "05f97da92e52a3e62cd90735427adb41587b396565a731be51707e4b62ba96a8", True),
            Lane("0.4.1-beta.3", 4000265, "ee266b3fe3b3c76546a6f425dc1ad86c3c5ba161529e59791595cd41b882795b", False),
        )
    if version == "0.4.1-beta.3":
        return (
            *predecessor_lanes("0.4.1-beta.2")[:2],
            Lane("0.4.1-beta.2", 4000264, "2fccd55c02ac0007fdf9a6d00812b38ee2217e7c276265d814e0523c981786af", True),
            Lane("0.4.1-beta.2", 4000264, "0ac43e3153342ae2f579143e453f25f74f334c4cde3c6f21ad10601e7b9eb6db", False),
        )
    if version == "0.4.1-beta.2":
        return (
            *predecessor_lanes("0.4.1-beta.1")[:2],
            Lane("0.4.1-beta.1", 4000263, "cb4df73e7b04780b8c0c7337f6e1d938fefdcd5c865691cee280847b8f85d834", True),
            Lane("0.4.1-beta.1", 4000263, "58a2bc5ce102c5389ef60ec385351ce21fb0df9590aea8b481dbbf4c2fc2354b", False),
        )
    if version == "0.4.1-beta.1":
        return (
            Lane("0.4.0", 4000262, "51cd5f155bdec3cf673d6a382934ca5f0df14279474a67298889f06fd118500b", True),
            Lane("0.4.0", 4000262, "1bd874f1e49107190572b33697ab77ed581e05c64d04e0c8553c7daf5df7f228", False),
            *predecessor_lanes("0.4.0")[2:],
        )
    if version == "0.4.0":
        return (
            *predecessor_lanes("0.4.0-beta.1")[:2],
            Lane("0.4.0-beta.1", 4000261, "4988e784227020e20dd1185127a4a72058f700148eafbca8250acc65fd617304", True),
            Lane("0.4.0-beta.1", 4000261, "32290a81fb230a28e735397d053b8c4caff5e1d5898775f681a31f03d1656eea", False),
        )
    if version == "0.4.0-beta.1":
        return (
            Lane("0.3.9", 4000260, "7d1ba6aaf2af140f2b1d2538ac2727a1d2d149b9ae1b132557ed6182a099cc16", True),
            Lane("0.3.9", 4000260, "40ebdd868d75a143dc789eeb834a564b3e1839c4549faccd222070854ec18f6c", False),
            *predecessor_lanes("0.3.9")[2:],
        )
    if not _VERSION.fullmatch(version) or tuple(map(int, version.split("."))) <= (0, 3, 3):
        raise ValueError("This gate requires a canonical stable version above 0.3.3")
    if version == "0.3.4":
        return (
            Lane("0.3.3", 4000253, "07fd0848944f71d0c2d7b1d8a73bc7170757c95ec5238119e397ccb6a89ba06b", True),
            Lane("0.3.3", 4000253, "94f1e754a902603b9f96fba7dbfef05f6b341c25cf6de2d795e1015670528f8b", False),
        )
    if version == "0.3.6":
        return (
            Lane("0.3.5", 4000256, "d91f80c913728ade4394c740266cc03c178dc2484d289c68385f6edb1ae775df", True),
            Lane("0.3.5", 4000256, "5b648cadd955139d1babc3b054de20974b1776c1a8fc9aa93d1e2056321cc0cd", False),
            Lane("0.3.5-beta.1", 4000255, "7ac570c5518847d4c15943e181bcb278706dca0fe931ceaff7357d05042ecdfd", True),
            Lane("0.3.5-beta.1", 4000255, "ea66ee3968897d8015d6d76df16445cc0936a476cc003798acf11c2ff9783f12", False),
        )
    if version == "0.3.7":
        return (
            Lane("0.3.6", 4000257, "342a3a569e6950a5e2b76649ec2c0d69aaafb3cf193b97b77b795a9d5e899e90", True),
            Lane("0.3.6", 4000257, "2d5b146745d5d46905ff5f3c04df3e352bdfebb0c1521cdba1d42cfb0e8ba1d2", False),
            Lane("0.3.5-beta.1", 4000255, "7ac570c5518847d4c15943e181bcb278706dca0fe931ceaff7357d05042ecdfd", True),
            Lane("0.3.5-beta.1", 4000255, "ea66ee3968897d8015d6d76df16445cc0936a476cc003798acf11c2ff9783f12", False),
        )
    if version == "0.3.8":
        return (
            Lane("0.3.7", 4000258, "0cf3882a8a4ff59ef6561f6861c90fdda9ebd043e1d0ea7ad512966e449755db", True),
            Lane("0.3.7", 4000258, "63244bba4860d4206beacc9af94705acd92dff5fc97e3bf49f766a2c22f3560a", False),
            Lane("0.3.5-beta.1", 4000255, "7ac570c5518847d4c15943e181bcb278706dca0fe931ceaff7357d05042ecdfd", True),
            Lane("0.3.5-beta.1", 4000255, "ea66ee3968897d8015d6d76df16445cc0936a476cc003798acf11c2ff9783f12", False),
        )
    if version == "0.3.9":
        return (
            Lane("0.3.8", 4000259, "f3a91e71b7539d367f39870d69ecf357022fd45bc27f6dda77b0544c5f1985c2", True),
            Lane("0.3.8", 4000259, "5f41bda9b3ba56353cd20b56e8eab0aab2590fb97bfd51fc27a00f373cf9fe57", False),
            *predecessor_lanes("0.3.8")[2:],
        )
    if version != "0.3.5":
        raise ValueError("Populate exact published predecessors before preparing this stable release")
    return (
        Lane("0.3.4", 4000254, "d0b9c14d9aa8ac19f36cba155f682cce248080eff6ed72f966d1cce4ff49a82b", True),
        Lane("0.3.4", 4000254, "a2cc39c1d1edf364fe4545e088eeccfddc75d41e2bf017b13b4ee9e734839430", False),
        Lane("0.3.5-beta.1", 4000255, "7ac570c5518847d4c15943e181bcb278706dca0fe931ceaff7357d05042ecdfd", True),
        Lane("0.3.5-beta.1", 4000255, "ea66ee3968897d8015d6d76df16445cc0936a476cc003798acf11c2ff9783f12", False),
    )
