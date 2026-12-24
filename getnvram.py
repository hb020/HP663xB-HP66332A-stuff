import argparse
import math
import re
import struct

import pyvisa

# Ths program is used to extract and interpret NVRAM contents from HP/Agilent/Keysight 663xx power supplies.
# The stock 01.03/01.04 and same-family extended 02.03/02.04 ROMs share the word layout.
# Other models in the related series that use these exact firmware revisions may also work, but this has not 
# been verified.

# The instrumements must use SCPI language mode, not COMP mode.

# This code connects to the instrument via a VXI-11 gateway connection. 
# It is easy to adapt to other connection types. 

GATEWAY_ADDRESS = "192.168.7.207"

# NVRAM word address map, traced from the supplied 66332A A.01.03
# and 663xB A.01.04 firmware. These are DIAG:EEPR? word addresses,
# not physical byte offsets. The 66332A has 131 words (0x00-0x82); the
# 663xB has 132 (0x00-0x83). Physical EEPROM capacity is not established.
# Some values are TMS320 floating-point numbers, not IEEE floats.
# "unsure" means the exact meaning is not established; no word was proven
# unused. Some fields or features may not be active on every model.
# Evidence: the two families' analysis/firmware.asm and firmware.pseudo.c;
# section validators A:0x2BF0/B:0x2C17 and state saves A:0x6191/B:0x61FE.
#
# CAL section, both families:
# Address | Meaning
# 0x00    | CAL checksum
# 0x01    | Voltage acquisition calibration gain
# 0x02    | Voltage acquisition calibration offset
# 0x03    | Current acquisition calibration gain, firmware path 2
# 0x04    | Current acquisition calibration offset, firmware path 2
# 0x05    | Current acquisition calibration gain, firmware path 4
# 0x06    | Current acquisition calibration offset, firmware path 4
# 0x07    | Current acquisition calibration gain, firmware path 8
# 0x08    | Current acquisition calibration offset, firmware path 8
# 0x09    | Voltage-programming DAC calibration gain
# 0x0A    | Voltage-programming DAC calibration offset
# 0x0B    | Current-programming DAC calibration gain
# 0x0C    | Current-programming DAC calibration offset
# 0x0D    | Overvoltage-protection DAC calibration gain
# 0x0E    | Overvoltage-protection DAC calibration offset
# 0x0F    | DAC channel 1 calibration gain; physical function unsure
# 0x10    | DAC channel 1 calibration offset; physical function unsure
# 0x11    | DC:NEG calibration gain, DAC channel 3
# 0x12    | DC:NEG calibration offset, DAC channel 3
# 0x13    | AC calibration analog/DAC trim in low byte; other bits unsure
#
# RDO section, 66332A:
# Address | Meaning
# 0x14    | RDO checksum
# 0x15    | Model number
# 0x16    | Option number reported by *OPT?
# 0x17    | Model-profile selector: 0x01=66332A (see full mapping below)
# 0x18    | Model suffix in low byte and model/feature flags
# 0x19    | Maximum voltage
# 0x1A    | Maximum current
# 0x1B    | Low current-measurement range upper bound
# 0x1C    | Maximum overvoltage-protection level
# 0x1D    | unsure
# 0x1E    | Current level used during output initialization; exact role unsure
# 0x1F    | Packed timing/delay parameters
# 0x20    | Packed voltage-DAC calibration reference codes
# 0x21    | Packed overvoltage and DC:NEG DAC calibration reference codes
# 0x22    | Packed current-DAC calibration reference codes
# 0x23    | Packed display-format precision fields
# 0x24    | unsure
# 0x25    | unsure
# 0x26    | DAC calibration validation reference; exact role unsure
# 0x27    | *RST protection delay if feature set and status bit 3 clear
# 0x28    | *RST protection delay otherwise
# 0x29    | Measurement histogram threshold
# 0x2A    | AC calibration reference; exact role unsure
#
# RDO section, 663xB:
# Address | Meaning
# 0x14    | RDO checksum
# 0x15    | Model number
# 0x16    | Option number reported by *OPT?
# 0x17    | Model-profile selector: 0x07=6632B, 0x08=6633B, 0x09=6634B
# 0x18    | Model suffix used in identification
# 0x19    | Model/feature flags
# 0x1A    | Maximum voltage
# 0x1B    | Maximum current
# 0x1C    | Low current-measurement range upper bound
# 0x1D    | Maximum overvoltage-protection level
# 0x1E    | unsure
# 0x1F    | Current level used during output initialization; exact role unsure
# 0x20    | Packed timing/delay parameters
# 0x21    | Packed voltage-DAC calibration reference codes
# 0x22    | Packed overvoltage and DC:NEG DAC calibration reference codes
# 0x23    | Packed current-DAC calibration reference codes
# 0x24    | Packed display-format precision fields
# 0x25    | unsure
# 0x26    | unsure
# 0x27    | DAC calibration validation reference; exact role unsure
# 0x28    | *RST protection delay if feature set and status bit 3 clear
# 0x29    | *RST protection delay otherwise
# 0x2A    | Measurement histogram threshold
# 0x2B    | AC calibration reference; exact role unsure
#
# For those protection delays, the feature is bit 10 of 66332A word 0x18
# or bit 2 of 663xB word 0x19; the status is the serial 0xCC reply.
#
# RST, CONFIG and STATE sections. The extra 663xB RDO word shifts these
# addresses by one; RST and each of the four saved states use the same
# 16-word record layout.
# 66332A | 663xB | Meaning
# 0x2B   | 0x2C  | RST checksum
# 0x2C   | 0x2D  | RST: immediate voltage
# 0x2D   | 0x2E  | RST: triggered voltage
# 0x2E   | 0x2F  | RST: immediate current
# 0x2F   | 0x30  | RST: triggered current
# 0x30   | 0x31  | RST: voltage protection level
# 0x31   | 0x32  | RST: output protection delay
# 0x32   | 0x33  | RST: acquisition sweep offset points
# 0x33   | 0x34  | RST: acquisition sweep points
# 0x34   | 0x35  | RST: acquisition sweep time interval
# 0x35   | 0x36  | RST: voltage acquisition trigger count
# 0x36   | 0x37  | RST: voltage acquisition trigger hysteresis
# 0x37   | 0x38  | RST: voltage acquisition trigger level
# 0x38   | 0x39  | RST: current acquisition trigger count
# 0x39   | 0x3A  | RST: current acquisition trigger hysteresis
# 0x3A   | 0x3B  | RST: current acquisition trigger level
# 0x3B   | 0x3C  | RST: packed state flags, detailed below
# 0x3C   | 0x3D  | CONFIG checksum
# 0x3D   | 0x3E  | Configuration: GPIB, serial settings, SRE, ESE, PSC and SYST:LANG
# 0x3E   | 0x3F  | Configuration flags, including COMP PON and relay power-on
# 0x3F   | 0x40  | Front-panel acquisition sample count
# 0x40   | 0x41  | Front-panel acquisition sample interval
# 0x41   | 0x42  | Calibration passcode
# 0x42   | 0x43  | STATE checksum
# 0x43   | 0x44  | State 0: immediate voltage
# 0x44   | 0x45  | State 0: triggered voltage
# 0x45   | 0x46  | State 0: immediate current
# 0x46   | 0x47  | State 0: triggered current
# 0x47   | 0x48  | State 0: voltage protection level
# 0x48   | 0x49  | State 0: output protection delay
# 0x49   | 0x4A  | State 0: acquisition sweep offset points
# 0x4A   | 0x4B  | State 0: acquisition sweep points
# 0x4B   | 0x4C  | State 0: acquisition sweep time interval
# 0x4C   | 0x4D  | State 0: voltage acquisition trigger count
# 0x4D   | 0x4E  | State 0: voltage acquisition trigger hysteresis
# 0x4E   | 0x4F  | State 0: voltage acquisition trigger level
# 0x4F   | 0x50  | State 0: current acquisition trigger count
# 0x50   | 0x51  | State 0: current acquisition trigger hysteresis
# 0x51   | 0x52  | State 0: current acquisition trigger level
# 0x52   | 0x53  | State 0: packed state flags, detailed below
# 0x53   | 0x54  | State 1: immediate voltage
# 0x54   | 0x55  | State 1: triggered voltage
# 0x55   | 0x56  | State 1: immediate current
# 0x56   | 0x57  | State 1: triggered current
# 0x57   | 0x58  | State 1: voltage protection level
# 0x58   | 0x59  | State 1: output protection delay
# 0x59   | 0x5A  | State 1: acquisition sweep offset points
# 0x5A   | 0x5B  | State 1: acquisition sweep points
# 0x5B   | 0x5C  | State 1: acquisition sweep time interval
# 0x5C   | 0x5D  | State 1: voltage acquisition trigger count
# 0x5D   | 0x5E  | State 1: voltage acquisition trigger hysteresis
# 0x5E   | 0x5F  | State 1: voltage acquisition trigger level
# 0x5F   | 0x60  | State 1: current acquisition trigger count
# 0x60   | 0x61  | State 1: current acquisition trigger hysteresis
# 0x61   | 0x62  | State 1: current acquisition trigger level
# 0x62   | 0x63  | State 1: packed state flags, detailed below
# 0x63   | 0x64  | State 2: immediate voltage
# 0x64   | 0x65  | State 2: triggered voltage
# 0x65   | 0x66  | State 2: immediate current
# 0x66   | 0x67  | State 2: triggered current
# 0x67   | 0x68  | State 2: voltage protection level
# 0x68   | 0x69  | State 2: output protection delay
# 0x69   | 0x6A  | State 2: acquisition sweep offset points
# 0x6A   | 0x6B  | State 2: acquisition sweep points
# 0x6B   | 0x6C  | State 2: acquisition sweep time interval
# 0x6C   | 0x6D  | State 2: voltage acquisition trigger count
# 0x6D   | 0x6E  | State 2: voltage acquisition trigger hysteresis
# 0x6E   | 0x6F  | State 2: voltage acquisition trigger level
# 0x6F   | 0x70  | State 2: current acquisition trigger count
# 0x70   | 0x71  | State 2: current acquisition trigger hysteresis
# 0x71   | 0x72  | State 2: current acquisition trigger level
# 0x72   | 0x73  | State 2: packed state flags, detailed below
# 0x73   | 0x74  | State 3: immediate voltage
# 0x74   | 0x75  | State 3: triggered voltage
# 0x75   | 0x76  | State 3: immediate current
# 0x76   | 0x77  | State 3: triggered current
# 0x77   | 0x78  | State 3: voltage protection level
# 0x78   | 0x79  | State 3: output protection delay
# 0x79   | 0x7A  | State 3: acquisition sweep offset points
# 0x7A   | 0x7B  | State 3: acquisition sweep points
# 0x7B   | 0x7C  | State 3: acquisition sweep time interval
# 0x7C   | 0x7D  | State 3: voltage acquisition trigger count
# 0x7D   | 0x7E  | State 3: voltage acquisition trigger hysteresis
# 0x7E   | 0x7F  | State 3: voltage acquisition trigger level
# 0x7F   | 0x80  | State 3: current acquisition trigger count
# 0x80   | 0x81  | State 3: current acquisition trigger hysteresis
# 0x81   | 0x82  | State 3: current acquisition trigger level
# 0x82   | 0x83  | State 3: packed state flags, detailed below
#
# Packed state flags, in the RST and STATE records:
# Bits  | Meaning
# 0     | Output enabled
# 1     | Discrete fault indicator enabled
# 2-4   | Discrete fault indicator source
# 5-7   | Transient trigger source
# 8     | Continuous initiation
# 9-11  | Acquisition trigger source
# 12-13 | Voltage acquisition trigger slope
# 14-15 | Current acquisition trigger slope
# 16    | Current measurement range
# 17    | Current measurement autorange
# 18-19 | Current detector mode
# 20    | Measurement function
# 21    | Overcurrent protection enabled
# 22    | Relay enabled
# 23    | Relay polarity
# 27    | Voltage protection enabled
# 28    | Acquisition window type
# 29    | Capacitive output type
# Other bits: unsure.


# In the hidden menu (0 + 9 combination on the front panel), 
# the text "QA: Y.15" or "QA: F.07" comes from the ROM, not the NVRAM.

CAL_DESCRIPTIONS = (
    "CAL checksum",
    "Voltage acquisition calibration gain",
    "Voltage acquisition calibration offset",
    "Current acquisition calibration gain, firmware path 2",
    "Current acquisition calibration offset, firmware path 2",
    "Current acquisition calibration gain, firmware path 4",
    "Current acquisition calibration offset, firmware path 4",
    "Current acquisition calibration gain, firmware path 8",
    "Current acquisition calibration offset, firmware path 8",
    "Voltage-programming DAC calibration gain",
    "Voltage-programming DAC calibration offset",
    "Current-programming DAC calibration gain",
    "Current-programming DAC calibration offset",
    "Overvoltage-protection DAC calibration gain",
    "Overvoltage-protection DAC calibration offset",
    "DAC channel 1 calibration gain; physical function unsure",
    "DAC channel 1 calibration offset; physical function unsure",
    "DC:NEG calibration gain, DAC channel 3",
    "DC:NEG calibration offset, DAC channel 3",
    "AC calibration analog/DAC trim in low byte; other bits unsure",
)

RDO_DESCRIPTIONS: dict[str, tuple[str, ...]] = {
    "66332A": (
        "RDO checksum",
        "Model number",
        "Option number reported by *OPT?",
        "Model-profile selector",
        "Model/feature flags",
        "Maximum voltage",
        "Maximum current",
        "Low current-measurement range upper bound",
        "Maximum overvoltage-protection level",
        "unsure",
        "Current level used during output initialization; exact role unsure",
        "Packed timing/delay parameters",
        "Packed voltage-DAC calibration reference codes",
        "Packed overvoltage and DC:NEG DAC calibration reference codes",
        "Packed current-DAC calibration reference codes",
        "Packed display-format precision fields",
        "unsure",
        "unsure",
        "DAC calibration validation reference; exact role unsure",
        "*RST protection delay if feature set and status bit 3 clear",
        "*RST protection delay otherwise",
        "Measurement histogram threshold",
        "AC calibration reference; exact role unsure",
    ),
    "663xB": (
        "RDO checksum",
        "Model number",
        "Option number reported by *OPT?",
        "Model-profile selector",
        "Model suffix used in identification",
        "Model/feature flags",
        "Maximum voltage",
        "Maximum current",
        "Low current-measurement range upper bound",
        "Maximum overvoltage-protection level",
        "unsure",
        "Current level used during output initialization; exact role unsure",
        "Packed timing/delay parameters",
        "Packed voltage-DAC calibration reference codes",
        "Packed overvoltage and DC:NEG DAC calibration reference codes",
        "Packed current-DAC calibration reference codes",
        "Packed display-format precision fields",
        "unsure",
        "unsure",
        "DAC calibration validation reference; exact role unsure",
        "*RST protection delay if feature set and status bit 3 clear",
        "*RST protection delay otherwise",
        "Measurement histogram threshold",
        "AC calibration reference; exact role unsure",
    ),
}

# Values are selector-table entries in the stock ROMs, not NVRAM table indices.
# A.01.03 mapping is also documented in analysis/SCPI.md; B names and selector
# values come from the tables at ROM 0x139F and RAM 0x8803F7 in A.01.04.
MODEL_PROFILE_NAMES: dict[str, dict[int, str]] = {
    "66332A": {
        0x00: "HP66312A",
        0x01: "HP66332A",
        0x02: "HP6611C",
        0x0A: "HP66312J8",
        0x0B: "HP66308A",
        0x0C: "HP66311A",
        0x0D: "HP66311B",
        0x0E: "HP66312J9",
        0x10: "HP66311J1",
    },
    "663xB": {
        0x02: "HP6611C",
        0x03: "HP6612C",
        0x04: "HP6613C",
        0x05: "HP6614C",
        0x06: "HP6631B",
        0x07: "HP6632B",
        0x08: "HP6633B",
        0x09: "HP6634B",
    },
}

RST_STATE_FIELDS = (
    "immediate voltage",
    "triggered voltage",
    "immediate current",
    "triggered current",
    "voltage protection level",
    "output protection delay",
    "acquisition sweep offset points",
    "acquisition sweep points",
    "acquisition sweep time interval",
    "voltage acquisition trigger count",
    "voltage acquisition trigger hysteresis",
    "voltage acquisition trigger level",
    "current acquisition trigger count",
    "current acquisition trigger hysteresis",
    "current acquisition trigger level",
    "packed state flags",
)

# Types follow the corresponding description and state-field order above.
CAL_WORD_TYPES = ("checksum",) + ("TI float",) * 18 + ("bit field",)
RDO_WORD_TYPES_A = (
    "checksum", "TI float", "unsigned integer", "unsigned integer", "bit field",
    "TI float", "TI float", "TI float", "TI float", "unsure", "TI float",
    "bit field", "bit field", "bit field", "bit field", "bit field",
    "unsure", "unsure", "TI float", "TI float", "TI float", "TI float",
    "TI float",
)
RST_STATE_WORD_TYPES = (
    "TI float", "TI float", "TI float", "TI float", "TI float", "TI float",
    "signed integer", "unsigned integer", "TI float", "unsigned integer",
    "TI float", "TI float", "unsigned integer", "TI float", "TI float",
    "bit field",
)
CONFIG_WORD_TYPES = (
    "checksum", "bit field", "bit field", "unsigned integer", "TI float",
    "TI float",
)
NVRAM_WORD_TYPES = {
    "66332A": (
        CAL_WORD_TYPES + RDO_WORD_TYPES_A + ("checksum",) + RST_STATE_WORD_TYPES
        + CONFIG_WORD_TYPES + ("checksum",) + RST_STATE_WORD_TYPES * 4
    ),
    "663xB": (
        CAL_WORD_TYPES + RDO_WORD_TYPES_A[:4] + ("ASCII code",)
        + RDO_WORD_TYPES_A[4:] + ("checksum",) + RST_STATE_WORD_TYPES
        + CONFIG_WORD_TYPES + ("checksum",) + RST_STATE_WORD_TYPES * 4
    ),
}

# Field offsets follow the firmware; SRE/ESE names use programming guide tables 4-6 and 4-7.
STATE_FLAG_FIELDS = (
    ("Output enabled", 0, 1),
    ("Discrete fault indicator enabled", 1, 1),
    ("Discrete fault indicator source", 2, 3),
    ("Transient trigger source", 5, 3),
    ("Continuous initiation", 8, 1),
    ("Acquisition trigger source", 9, 3),
    ("Voltage acquisition trigger slope", 12, 2),
    ("Current acquisition trigger slope", 14, 2),
    ("Current measurement range", 16, 1),
    ("Current measurement autorange", 17, 1),
    ("Current detector mode", 18, 2),
    ("Measurement function", 20, 1),
    ("Overcurrent protection enabled", 21, 1),
    ("Relay enabled", 22, 1),
    ("Relay polarity", 23, 1),
    ("Voltage protection enabled", 27, 1),
    ("Acquisition window type", 28, 1),
    ("Capacitive output type", 29, 1),
)

CONFIG_FLAG_FIELDS = (
    tuple(
        (f"Stored *SRE {name}", bit, 1)
        for bit, name in enumerate((
            "reserved bit 0", "reserved bit 1", "reserved bit 2",
            "questionable status enable", "message available enable",
            "event status summary enable", "reserved bit 6",
            "operation status enable",
        ))
    )
    + tuple(
        (f"Stored *ESE {name}", bit + 8, 1)
        for bit, name in enumerate((
            "operation complete enable", "reserved bit 1", "query error enable",
            "device-dependent error enable", "execution error enable",
            "command error enable", "reserved bit 6", "power-on event enable",
        ))
    )
    + (
        ("Serial parity code", 16, 3),
        ("GPIB address", 19, 5),
        ("Serial baud rate code", 24, 4),
        ("Interface selection", 28, 1),
        ("*PSC", 29, 1),
        ("Output power-on state", 30, 1),
        ("SYST:LANG", 31, 1),
    )
)

CONFIG_CONTROL_FIELDS = (
    ("Serial flow control code", 0, 3),
    ("Remote inhibit mode", 3, 3),
    ("Digital function", 6, 1),
    ("COMP PON", 7, 1),
    ("COMP RLYPON", 8, 1),
    ("Stock configuration field (function unconfirmed)", 9, 1),
)

# Extended firmware A.02.03/A.02.04 stores the OUTP:REL:POL AUTO preference in this
# CONFIG flags bit (1 = AUTO). Must equal AUTO_BIT in common/relay_mode.inc.
RELAY_AUTO_BIT = 10
RELAY_AUTO_FIELD = ("OUTP:REL:POL AUTO (extended firmware)", RELAY_AUTO_BIT, 1)


def is_extended_firmware(firmware_revision: str) -> bool:
    """True for the A.02.03/A.02.04 extended ROMs, which define the AUTO bit."""
    return re.fullmatch(r"(?:A\.)?02\.0[34]", firmware_revision.strip()) is not None

RDO_PACKED_FIELDS: dict[int, tuple[tuple[str, int, int], ...]] = {
    0x1F: (("Sequencer delay low", 0, 16), ("Sequencer delay high", 16, 16)),
    0x20: (("Voltage DAC reference 1", 0, 12), ("Voltage DAC reference 2", 12, 12)),
    0x21: (
        ("Overvoltage DAC reference 1", 0, 8),
        ("Overvoltage DAC reference 2", 8, 8),
        ("DC:NEG DAC reference 1", 16, 8),
        ("DC:NEG DAC reference 2", 24, 8),
    ),
    0x22: (("Current DAC reference 1", 0, 12), ("Current DAC reference 2", 12, 12)),
    0x23: tuple(
        (f"Display format field {index} (meaning unsure)", index * 3, 3)
        for index in range(6)
    ),
}


def get_nvram_descriptions(device_family: str, extended: bool = False) -> dict[int, str]:
    descriptions: dict[int, str] = dict(enumerate(CAL_DESCRIPTIONS))
    descriptions.update(
        (0x14 + address, meaning)
        for address, meaning in enumerate(RDO_DESCRIPTIONS[device_family])
    )

    descriptions[0x17] = f"Model-profile selector"

    shift = int(device_family == "663xB")
    rst_start = 0x2B + shift
    descriptions[rst_start] = "RST checksum"
    descriptions.update(
        (rst_start + address + 1, f"RST: {meaning}")
        for address, meaning in enumerate(RST_STATE_FIELDS)
    )

    config_start = 0x3C + shift
    descriptions.update(
        {
            config_start: "CONFIG checksum",
            config_start + 1: "Configuration: GPIB, serial settings, SRE, ESE, PSC and SYST:LANG",
            config_start + 2: (
                f"Configuration flags; bit {RELAY_AUTO_BIT}: OUTP:REL:POL AUTO (extended firmware); "
                f"other bits 10-31: unsure in stock ROMs (not reserved)"
                if extended
                else "Configuration flags; bits 10-31: unsure in stock ROMs (not reserved)"
            ),
            config_start + 3: "Front-panel acquisition sample count",
            config_start + 4: "Front-panel acquisition sample interval",
            config_start + 5: "Calibration passcode",
        }
    )

    state_start = 0x42 + shift
    descriptions[state_start] = "STATE checksum"
    for slot in range(4):
        record_start = state_start + 1 + slot * len(RST_STATE_FIELDS)
        descriptions.update(
            (record_start + address, f"State {slot}: {meaning}")
            for address, meaning in enumerate(RST_STATE_FIELDS)
        )
    return descriptions


def _nvram_bit_fields(device_family: str, address: int, word: int, extended: bool = False) -> str:
    shift = int(device_family == "663xB")
    fields: tuple[tuple[str, int, int], ...]
    if address == 0x13:
        fields = (("Analog/DAC trim", 0, 8),)
    elif address == 0x18 + shift:
        if device_family == "66332A":
            fields = (
                ("Model suffix ASCII code", 0, 8),
                ("Buffered measurement restricted", 9, 1),
                ("DC:NEG calibration feature", 10, 1),
                ("Voltage protection state command available", 12, 1),
                ("Capacitive output type command available", 13, 1),
            )
        else:
            fields = (
                ("Buffered measurement restricted", 1, 1),
                ("DC:NEG calibration feature", 2, 1),
                ("Voltage protection state command available", 4, 1),
                ("Capacitive output type command available", 5, 1),
            )
    elif address - shift in RDO_PACKED_FIELDS:
        fields = RDO_PACKED_FIELDS[address - shift]
    elif address - shift == 0x3D:
        fields = CONFIG_FLAG_FIELDS
    elif address - shift == 0x3E:
        fields = CONFIG_CONTROL_FIELDS + ((RELAY_AUTO_FIELD,) if extended else ())
    elif address - shift in (0x3B, 0x52, 0x62, 0x72, 0x82):
        fields = STATE_FLAG_FIELDS
    else:
        raise ValueError(f"No bit field layout for {device_family} address {address}")

    parts: list[str] = []
    covered = 0
    for name, start, width in fields:
        mask = (1 << width) - 1
        covered |= mask << start
        if width == 1:
            bit_range = f"bit {start}"
        else:
            bit_range = f"bits [{start}-{start + width - 1}]"
        parts.append(f"{bit_range}: {name} = {(word >> start) & mask}")
    for bit in range(32):
        if not covered & (1 << bit):
            parts.append(f"bit {bit}: (unsure) = {(word >> bit) & 1}")
    return "<br/>".join(parts)


def nvram_value(device_family: str, address: int, word: int, extended: bool = False) -> str:
    if device_family not in NVRAM_WORD_TYPES:
        raise ValueError(f"Unknown device family: {device_family!r}")
    types = NVRAM_WORD_TYPES[device_family]
    if not 0 <= address < len(types):
        raise ValueError(f"Invalid NVRAM address for {device_family}: {address}")
    if not 0 <= word <= 0xFFFFFFFF:
        raise ValueError(f"Invalid NVRAM word: {word}")

    word_type = types[address]
    if word_type == "TI float":
        exponent = word >> 24
        if exponent == 0x80:
            return "0.0"
        exponent = exponent if exponent < 0x80 else exponent - 0x100
        fraction = (word & 0x7FFFFF) / 0x800000
        mantissa = -2.0 + fraction if word & 0x800000 else 1.0 + fraction
        return str(math.ldexp(mantissa, exponent))
    if word_type == "signed integer":
        return str(word if word < 0x80000000 else word - 0x100000000)
    if word_type == "unsigned integer":
        if address == 0x17:
            profile = MODEL_PROFILE_NAMES[device_family].get(word)
            if profile is not None:
                return profile
            return f"unknown model-profile selector 0x{word:08X}"
        return str(word)
    if word_type == "ASCII code":
        if 0x20 <= word <= 0x7E:
            return repr(chr(word)).replace("|", r"\|")
        return f"non-printable or invalid ASCII code 0x{word:08X}"
    if word_type == "bit field":
        return _nvram_bit_fields(device_family, address, word, extended)
    if word_type in ("checksum", "unsure"):
        return f"0x{word:08X}"
    raise ValueError(f"Unknown NVRAM word type: {word_type!r}")

# the program starts here

if __name__ == "__main__":

    parser = argparse.ArgumentParser(description="Export the instrument's calibration data and other NVRAM contents.")
    parser.add_argument("gpib_address", type=str, help="GPIB address of the instrument. Default: 1", nargs="?", default="1")
    parser.add_argument("calibration_passcode", type=int, help="numeric calibration passcode. Default: 0", nargs="?", default=0)
    parser.add_argument("-g", "--gateway-address", type=str, help=f"IP address of the VXI-11.2 GPIB gateway. Default: {GATEWAY_ADDRESS}", default=GATEWAY_ADDRESS)
    parser.add_argument("--bin", action="store_true", help="output the NVRAM data in binary format. Default: False")
    args = parser.parse_args()

    rm = pyvisa.ResourceManager()
    # if you use RS VISA, you may need inst0,.. instead of gpib0,..
    psu = rm.open_resource(f"TCPIP0::{args.gateway_address}::gpib0,{args.gpib_address}::INSTR") 


    if int(psu.query("CAL:STAT?")) != 0:  # type: ignore
        raise RuntimeError("Calibration mode is already enabled; refusing to proceed")

    idn = psu.query("*IDN?")  # type: ignore
    if not idn:
        raise RuntimeError("Failed to query instrument ID")
    if not isinstance(idn, str):
        raise RuntimeError(f"Unexpected IDN format: {idn!r}")
    if "," not in idn:
        raise RuntimeError(f"Unexpected IDN format: {idn!r}")
    idn_fields = idn.split(",")
    firmware_revision = idn_fields[-1].strip() if len(idn_fields) >= 4 else ""
    device_model = idn_fields[1].strip() if len(idn_fields) >= 2 else ""
    version_match = re.fullmatch(r"(?:A\.)?(?:01|02)\.(03|04)", firmware_revision)
    if not version_match:
        raise RuntimeError(
            f"Unsupported ROM version {firmware_revision!r}; expected 01.03, 02.03, 01.04 or 02.04"
        )
    is_66332a_layout = version_match.group(1) == "03"
    extended = is_extended_firmware(firmware_revision)

    print(f"Device model: {device_model}")
    print(f"Firmware revision: {firmware_revision}")

    if is_66332a_layout and device_model != "66332A":
        raise RuntimeError(
            f"Unexpected device model {device_model!r} for supported ROM version {firmware_revision!r}; expected '66332A'"
        )

    if not is_66332a_layout and device_model not in ("6631B", "6632B", "6633B", "6634B"):
        raise RuntimeError(
            f"Unexpected device model {device_model!r} for supported ROM version {firmware_revision!r}; expected '6631B', '6632B', '6633B', or '6634B'"
        )

    if is_66332a_layout:
        device_family = "66332A"
        num_words = 131
    else:
        device_family = "663xB"
        num_words = 132

    nvram_descriptions = get_nvram_descriptions(device_family, extended)
    nvram_types = NVRAM_WORD_TYPES[device_family]
    if len(nvram_descriptions) != num_words or len(nvram_types) != num_words:
        raise RuntimeError(f"Incomplete NVRAM map for {device_family}")

    enable_attempted = False
    words: list[int] = []
    try:
        enable_attempted = True
        psu.write(f"CAL:STAT ON,{args.calibration_passcode}") # type: ignore
        if int(psu.query("CAL:STAT?")) != 1:  # type: ignore
            raise RuntimeError("Instrument did not enable calibration mode")

        for address in range(num_words):
            reply = psu.query(f"DIAG:EEPR? {address},1,HEX").strip()  # type: ignore
            match = re.fullmatch(r"#H([0-9a-f]{1,8})", reply, re.IGNORECASE)  # type: ignore
            if not match:
                raise ValueError(f"Unexpected reply at word {address}: {reply!r}")
            words.append(int(match[1], 16))
    finally:
        if enable_attempted:
            psu.write("CAL:STAT OFF")  # type: ignore

    # Check all the checksums in the NVRAM
    checksum_addresses = [
        address for address, word_type in enumerate(nvram_types)
        if word_type == "checksum"
    ] + [len(words)]
    checksum_errors: list[str] = []
    for start, end in zip(checksum_addresses, checksum_addresses[1:]):
        if words[start] != (~sum(words[start + 1:end]) & 0xFFFFFFFF):
            checksum_errors.append(f"{nvram_descriptions[start]} mismatch")
    if checksum_errors:
        raise ValueError(f"{'; '.join(checksum_errors)}; no output file created")

    # Now save/print the NVRAM contents
    if not args.bin:
        fname = f"nvram_{args.gpib_address}.md" 
        print(f"Writing textual NVRAM contents to '{fname}' in markdown format ({num_words} values).")
        with open(fname, "w") as backup:
            backup.write("| Address | Value (Hex) | Value (Dec) | Type | Value | Description |\n")
            backup.write("|---------|-------------|-------------|------|-------|-------------|\n")
            address = 0
            for word in words:
                description = nvram_descriptions[address]
                value = nvram_value(device_family, address, word, extended)
                backup.write(f"| {address:03d} | {word:08X} | {word} | {nvram_types[address]} | {value} | {description} |\n")
                address += 1
            backup.write("\n")

    else:
        fname = f"nvram_{args.gpib_address}.bin"
        print(f"Writing binary NVRAM contents to '{fname}', {num_words} words ({num_words * 4} bytes).")
        with open(fname, "wb") as backup:
            backup.write(struct.pack(f"<{num_words}I", *words))
    print("Done.")
