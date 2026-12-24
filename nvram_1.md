| Address | Value (Hex) | Value (Dec) | Type | Value | Description |
|---------|-------------|-------------|------|-------|-------------|
| 000 | 338F7BF5 | 865041397 | checksum | 0x338F7BF5 | CAL checksum |
| 001 | F529A5E7 | 4113147367 | TI float | 0.0006471559754572809 | Voltage acquisition calibration gain |
| 002 | F2D71A40 | 4074183232 | TI float | -8.053658530116081e-05 | Voltage acquisition calibration offset |
| 003 | EB2B7470 | 3945493616 | TI float | 6.387190296663903e-07 | Current acquisition calibration gain, firmware path 2 |
| 004 | EC29A52F | 3962152239 | TI float | 1.263955596186861e-06 | Current acquisition calibration offset, firmware path 2 |
| 005 | F360313D | 4083167549 | TI float | 0.00021380647376645356 | Current acquisition calibration gain, firmware path 4 |
| 006 | F5B48B94 | 4122250132 | TI float | -0.00077611836604774 | Current acquisition calibration offset, firmware path 4 |
| 007 | F39FF228 | 4087345704 | TI float | -0.00021367461886256933 | Current acquisition calibration gain, firmware path 8 |
| 008 | F7891EC9 | 4152958665 | TI float | -0.003767085960134864 | Current acquisition calibration offset, firmware path 8 |
| 009 | 07456CC9 | 121990345 | TI float | 197.42494201660156 | Voltage-programming DAC calibration gain |
| 010 | 0409C755 | 67749717 | TI float | 17.22233009338379 | Voltage-programming DAC calibration offset |
| 011 | 093B1905 | 154867973 | TI float | 748.3909301757812 | Current-programming DAC calibration gain |
| 012 | 0627F809 | 103282697 | TI float | 83.98444366455078 | Current-programming DAC calibration offset |
| 013 | 031ADCD5 | 52092117 | TI float | 9.678914070129395 | Overvoltage-protection DAC calibration gain |
| 014 | 04105CD2 | 68181202 | TI float | 18.04532241821289 | Overvoltage-protection DAC calibration offset |
| 015 | 000A3D71 | 671089 | TI float | 1.0800000429153442 | DAC channel 1 calibration gain; physical function unsure |
| 016 | 07130000 | 118685696 | TI float | 147.0 | DAC channel 1 calibration offset; physical function unsure |
| 017 | 08959855 | 144021589 | TI float | -468.8099060058594 | DC:NEG calibration gain, DAC channel 3 |
| 018 | 074C8769 | 122455913 | TI float | 204.52894592285156 | DC:NEG calibration offset, DAC channel 3 |
| 019 | 00000080 | 128 | bit field | bits [0-7]: Analog/DAC trim = 128<br/>bit 8: (unsure) = 0<br/>bit 9: (unsure) = 0<br/>bit 10: (unsure) = 0<br/>bit 11: (unsure) = 0<br/>bit 12: (unsure) = 0<br/>bit 13: (unsure) = 0<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 0<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | AC calibration analog/DAC trim in low byte; other bits unsure |
| 020 | 679BC92D | 1738262829 | checksum | 0x679BC92D | RDO checksum |
| 021 | 10018E00 | 268537344 | TI float | 66332.0 | Model number |
| 022 | 00000000 | 0 | unsigned integer | 0 | Option number reported by *OPT? |
| 023 | 00000001 | 1 | unsigned integer | HP66332A | Model-profile selector |
| 024 | 28321C41 | 674372673 | bit field | bits [0-7]: Model suffix ASCII code = 65<br/>bit 9: Buffered measurement restricted = 0<br/>bit 10: DC:NEG calibration feature = 1<br/>bit 12: Voltage protection state command available = 1<br/>bit 13: Capacitive output type command available = 0<br/>bit 8: (unsure) = 0<br/>bit 11: (unsure) = 1<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 1<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 1<br/>bit 21: (unsure) = 1<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 1<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 1<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Model/feature flags |
| 025 | 0423CCCD | 69455053 | TI float | 20.475000381469727 | Maximum voltage |
| 026 | 0223CD36 | 35900726 | TI float | 5.118800163269043 | Maximum current |
| 027 | FA23D70A | 4196652810 | TI float | 0.019999999552965164 | Low current-measurement range upper bound |
| 028 | 04300000 | 70254592 | TI float | 22.0 | Maximum overvoltage-protection level |
| 029 | 80000000 | 2147483648 | unsure | 0x80000000 | unsure |
| 030 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | Current level used during output initialization; exact role unsure |
| 031 | 000A000A | 655370 | bit field | bits [0-15]: Sequencer delay low = 10<br/>bits [16-31]: Sequencer delay high = 10 | Packed timing/delay parameters |
| 032 | 00D4812C | 13926700 | bit field | bits [0-11]: Voltage DAC reference 1 = 300<br/>bits [12-23]: Voltage DAC reference 2 = 3400<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed voltage-DAC calibration reference codes |
| 033 | 02EDD228 | 49140264 | bit field | bits [0-7]: Overvoltage DAC reference 1 = 40<br/>bits [8-15]: Overvoltage DAC reference 2 = 210<br/>bits [16-23]: DC:NEG DAC reference 1 = 237<br/>bits [24-31]: DC:NEG DAC reference 2 = 2 | Packed overvoltage and DC:NEG DAC calibration reference codes |
| 034 | 00D4812C | 13926700 | bit field | bits [0-11]: Current DAC reference 1 = 300<br/>bits [12-23]: Current DAC reference 2 = 3400<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed current-DAC calibration reference codes |
| 035 | 0001D99D | 121245 | bit field | bits [0-2]: Display format field 0 (meaning unsure) = 5<br/>bits [3-5]: Display format field 1 (meaning unsure) = 3<br/>bits [6-8]: Display format field 2 (meaning unsure) = 6<br/>bits [9-11]: Display format field 3 (meaning unsure) = 4<br/>bits [12-14]: Display format field 4 (meaning unsure) = 5<br/>bits [15-17]: Display format field 5 (meaning unsure) = 3<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed display-format precision fields |
| 036 | 00280A46 | 2624070 | unsure | 0x00280A46 | unsure |
| 037 | F79F000C | 4154392588 | unsure | 0xF79F000C | unsure |
| 038 | F823D70A | 4163098378 | TI float | 0.004999999888241291 | DAC calibration validation reference; exact role unsure |
| 039 | F903126F | 4177728111 | TI float | 0.00800000037997961 | *RST protection delay if feature set and status bit 3 clear |
| 040 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | *RST protection delay otherwise |
| 041 | F94CCCCD | 4182559949 | TI float | 0.012500000186264515 | Measurement histogram threshold |
| 042 | F990CB29 | 4187015977 | TI float | -0.014600000344216824 | AC calibration reference; exact role unsure |
| 043 | D99A2912 | 3650758930 | checksum | 0xD99A2912 | RST checksum |
| 044 | 80000000 | 2147483648 | TI float | 0.0 | RST: immediate voltage |
| 045 | 80000000 | 2147483648 | TI float | 0.0 | RST: triggered voltage |
| 046 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | RST: immediate current |
| 047 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | RST: triggered current |
| 048 | 04300000 | 70254592 | TI float | 22.0 | RST: voltage protection level |
| 049 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | RST: output protection delay |
| 050 | 00000000 | 0 | signed integer | 0 | RST: acquisition sweep offset points |
| 051 | 00000800 | 2048 | unsigned integer | 2048 | RST: acquisition sweep points |
| 052 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | RST: acquisition sweep time interval |
| 053 | 00000001 | 1 | unsigned integer | 1 | RST: voltage acquisition trigger count |
| 054 | 80000000 | 2147483648 | TI float | 0.0 | RST: voltage acquisition trigger hysteresis |
| 055 | 80000000 | 2147483648 | TI float | 0.0 | RST: voltage acquisition trigger level |
| 056 | 00000001 | 1 | unsigned integer | 1 | RST: current acquisition trigger count |
| 057 | 80000000 | 2147483648 | TI float | 0.0 | RST: current acquisition trigger hysteresis |
| 058 | 80000000 | 2147483648 | TI float | 0.0 | RST: current acquisition trigger level |
| 059 | 38090600 | 940115456 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 2<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | RST: packed state flags |
| 060 | 6AF51B10 | 1794448144 | checksum | 0x6AF51B10 | CONFIG checksum |
| 061 | 25080000 | 621281280 | bit field | bit 0: Stored *SRE reserved bit 0 = 0<br/>bit 1: Stored *SRE reserved bit 1 = 0<br/>bit 2: Stored *SRE reserved bit 2 = 0<br/>bit 3: Stored *SRE questionable status enable = 0<br/>bit 4: Stored *SRE message available enable = 0<br/>bit 5: Stored *SRE event status summary enable = 0<br/>bit 6: Stored *SRE reserved bit 6 = 0<br/>bit 7: Stored *SRE operation status enable = 0<br/>bit 8: Stored *ESE operation complete enable = 0<br/>bit 9: Stored *ESE reserved bit 1 = 0<br/>bit 10: Stored *ESE query error enable = 0<br/>bit 11: Stored *ESE device-dependent error enable = 0<br/>bit 12: Stored *ESE execution error enable = 0<br/>bit 13: Stored *ESE command error enable = 0<br/>bit 14: Stored *ESE reserved bit 6 = 0<br/>bit 15: Stored *ESE power-on event enable = 0<br/>bits [16-18]: Serial parity code = 0<br/>bits [19-23]: GPIB address = 1<br/>bits [24-27]: Serial baud rate code = 5<br/>bit 28: Interface selection = 0<br/>bit 29: *PSC = 1<br/>bit 30: Output power-on state = 0<br/>bit 31: SYST:LANG = 0 | Configuration: GPIB, serial settings, SRE, ESE, PSC and SYST:LANG |
| 062 | 00000030 | 48 | bit field | bits [0-2]: Serial flow control code = 0<br/>bits [3-5]: Remote inhibit mode = 6<br/>bit 6: Digital function = 0<br/>bit 7: COMP PON = 0<br/>bit 8: COMP RLYPON = 0<br/>bit 9: Stock configuration field (function unconfirmed) = 0<br/>bit 10: (unsure) = 0<br/>bit 11: (unsure) = 0<br/>bit 12: (unsure) = 0<br/>bit 13: (unsure) = 0<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 0<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Configuration flags; bits 10-31: unsure in stock ROMs (not reserved) |
| 063 | 00000800 | 2048 | unsigned integer | 2048 | Front-panel acquisition sample count |
| 064 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | Front-panel acquisition sample interval |
| 065 | 80000000 | 2147483648 | TI float | 0.0 | Calibration passcode |
| 066 | 775086E5 | 2001766117 | checksum | 0x775086E5 | STATE checksum |
| 067 | 80000000 | 2147483648 | TI float | 0.0 | State 0: immediate voltage |
| 068 | 80000000 | 2147483648 | TI float | 0.0 | State 0: triggered voltage |
| 069 | FC4CCCCC | 4232891596 | TI float | 0.09999999403953552 | State 0: immediate current |
| 070 | FC4CCCCC | 4232891596 | TI float | 0.09999999403953552 | State 0: triggered current |
| 071 | 04300000 | 70254592 | TI float | 22.0 | State 0: voltage protection level |
| 072 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 0: output protection delay |
| 073 | 00000000 | 0 | signed integer | 0 | State 0: acquisition sweep offset points |
| 074 | 00000800 | 2048 | unsigned integer | 2048 | State 0: acquisition sweep points |
| 075 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 0: acquisition sweep time interval |
| 076 | 00000001 | 1 | unsigned integer | 1 | State 0: voltage acquisition trigger count |
| 077 | 80000000 | 2147483648 | TI float | 0.0 | State 0: voltage acquisition trigger hysteresis |
| 078 | 80000000 | 2147483648 | TI float | 0.0 | State 0: voltage acquisition trigger level |
| 079 | 00000001 | 1 | unsigned integer | 1 | State 0: current acquisition trigger count |
| 080 | 80000000 | 2147483648 | TI float | 0.0 | State 0: current acquisition trigger hysteresis |
| 081 | 80000000 | 2147483648 | TI float | 0.0 | State 0: current acquisition trigger level |
| 082 | 380B0600 | 940246528 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 1<br/>bits [18-19]: Current detector mode = 2<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 0: packed state flags |
| 083 | 80000000 | 2147483648 | TI float | 0.0 | State 1: immediate voltage |
| 084 | 80000000 | 2147483648 | TI float | 0.0 | State 1: triggered voltage |
| 085 | F923D709 | 4179875593 | TI float | 0.009999998845160007 | State 1: immediate current |
| 086 | F923D709 | 4179875593 | TI float | 0.009999998845160007 | State 1: triggered current |
| 087 | 04300000 | 70254592 | TI float | 22.0 | State 1: voltage protection level |
| 088 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 1: output protection delay |
| 089 | 00000000 | 0 | signed integer | 0 | State 1: acquisition sweep offset points |
| 090 | 00000800 | 2048 | unsigned integer | 2048 | State 1: acquisition sweep points |
| 091 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 1: acquisition sweep time interval |
| 092 | 00000001 | 1 | unsigned integer | 1 | State 1: voltage acquisition trigger count |
| 093 | 80000000 | 2147483648 | TI float | 0.0 | State 1: voltage acquisition trigger hysteresis |
| 094 | 80000000 | 2147483648 | TI float | 0.0 | State 1: voltage acquisition trigger level |
| 095 | 00000001 | 1 | unsigned integer | 1 | State 1: current acquisition trigger count |
| 096 | 80000000 | 2147483648 | TI float | 0.0 | State 1: current acquisition trigger hysteresis |
| 097 | 80000000 | 2147483648 | TI float | 0.0 | State 1: current acquisition trigger level |
| 098 | 384A0600 | 944375296 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 0<br/>bit 17: Current measurement autorange = 1<br/>bits [18-19]: Current detector mode = 2<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 1<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 1: packed state flags |
| 099 | 80000000 | 2147483648 | TI float | 0.0 | State 2: immediate voltage |
| 100 | 80000000 | 2147483648 | TI float | 0.0 | State 2: triggered voltage |
| 101 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | State 2: immediate current |
| 102 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | State 2: triggered current |
| 103 | 04300000 | 70254592 | TI float | 22.0 | State 2: voltage protection level |
| 104 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 2: output protection delay |
| 105 | 00000000 | 0 | signed integer | 0 | State 2: acquisition sweep offset points |
| 106 | 00000800 | 2048 | unsigned integer | 2048 | State 2: acquisition sweep points |
| 107 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 2: acquisition sweep time interval |
| 108 | 00000001 | 1 | unsigned integer | 1 | State 2: voltage acquisition trigger count |
| 109 | 80000000 | 2147483648 | TI float | 0.0 | State 2: voltage acquisition trigger hysteresis |
| 110 | 80000000 | 2147483648 | TI float | 0.0 | State 2: voltage acquisition trigger level |
| 111 | 00000001 | 1 | unsigned integer | 1 | State 2: current acquisition trigger count |
| 112 | 80000000 | 2147483648 | TI float | 0.0 | State 2: current acquisition trigger hysteresis |
| 113 | 80000000 | 2147483648 | TI float | 0.0 | State 2: current acquisition trigger level |
| 114 | 38090600 | 940115456 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 2<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 2: packed state flags |
| 115 | 80000000 | 2147483648 | TI float | 0.0 | State 3: immediate voltage |
| 116 | 80000000 | 2147483648 | TI float | 0.0 | State 3: triggered voltage |
| 117 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | State 3: immediate current |
| 118 | FF030A91 | 4278389393 | TI float | 0.5118799805641174 | State 3: triggered current |
| 119 | 04300000 | 70254592 | TI float | 22.0 | State 3: voltage protection level |
| 120 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 3: output protection delay |
| 121 | 00000000 | 0 | signed integer | 0 | State 3: acquisition sweep offset points |
| 122 | 00000800 | 2048 | unsigned integer | 2048 | State 3: acquisition sweep points |
| 123 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 3: acquisition sweep time interval |
| 124 | 00000001 | 1 | unsigned integer | 1 | State 3: voltage acquisition trigger count |
| 125 | 80000000 | 2147483648 | TI float | 0.0 | State 3: voltage acquisition trigger hysteresis |
| 126 | 80000000 | 2147483648 | TI float | 0.0 | State 3: voltage acquisition trigger level |
| 127 | 00000001 | 1 | unsigned integer | 1 | State 3: current acquisition trigger count |
| 128 | 80000000 | 2147483648 | TI float | 0.0 | State 3: current acquisition trigger hysteresis |
| 129 | 80000000 | 2147483648 | TI float | 0.0 | State 3: current acquisition trigger level |
| 130 | 38090600 | 940115456 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 2<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 3: packed state flags |

