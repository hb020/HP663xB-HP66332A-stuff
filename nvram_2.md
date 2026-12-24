| Address | Value (Hex) | Value (Dec) | Type | Value | Description |
|---------|-------------|-------------|------|-------|-------------|
| 000 | 4C50A395 | 1280353173 | checksum | 0x4C50A395 | CAL checksum |
| 001 | F75299F4 | 4149385716 | TI float | 0.0032135220244526863 | Voltage acquisition calibration gain |
| 002 | F7904D68 | 4153429352 | TI float | -0.003657495602965355 | Voltage acquisition calibration offset |
| 003 | EB2B6D7D | 3945491837 | TI float | 6.386179052242369e-07 | Current acquisition calibration gain, firmware path 2 |
| 004 | E32CDA4C | 3811367500 | TI float | 2.515338159980729e-09 | Current acquisition calibration offset, firmware path 2 |
| 005 | F1237AAA | 4045634218 | TI float | 3.897646820405498e-05 | Current acquisition calibration gain, firmware path 4 |
| 006 | F18450FC | 4051980540 | TI float | -6.0006059356965125e-05 | Current acquisition calibration offset, firmware path 4 |
| 007 | F1DC8E92 | 4057763474 | TI float | -3.896786802215502e-05 | Current acquisition calibration gain, firmware path 8 |
| 008 | E86E7800 | 3899553792 | TI float | 1.1104566510766745e-07 | Current acquisition calibration offset, firmware path 8 |
| 009 | 051D008F | 85786767 | TI float | 39.250545501708984 | Voltage-programming DAC calibration gain |
| 010 | 04078EC0 | 67604160 | TI float | 16.9447021484375 | Voltage-programming DAC calibration offset |
| 011 | 0B6C441F | 191644703 | TI float | 3780.257568359375 | Current-programming DAC calibration gain |
| 012 | 061D1AE2 | 102570722 | TI float | 78.55250549316406 | Current-programming DAC calibration offset |
| 013 | 0076A2C4 | 7774916 | TI float | 1.926842212677002 | Overvoltage-protection DAC calibration gain |
| 014 | 04112A36 | 68233782 | TI float | 18.145610809326172 | Overvoltage-protection DAC calibration offset |
| 015 | 000A3D71 | 671089 | TI float | 1.0800000429153442 | DAC channel 1 calibration gain; physical function unsure |
| 016 | 07130000 | 118685696 | TI float | 147.0 | DAC channel 1 calibration offset; physical function unsure |
| 017 | 0BEC747E | 200045694 | TI float | -2360.71923828125 | DC:NEG calibration gain, DAC channel 3 |
| 018 | 0741ED54 | 121761108 | TI float | 193.92706298828125 | DC:NEG calibration offset, DAC channel 3 |
| 019 | 00000080 | 128 | bit field | bits [0-7]: Analog/DAC trim = 128<br/>bit 8: (unsure) = 0<br/>bit 9: (unsure) = 0<br/>bit 10: (unsure) = 0<br/>bit 11: (unsure) = 0<br/>bit 12: (unsure) = 0<br/>bit 13: (unsure) = 0<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 0<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | AC calibration analog/DAC trim in low byte; other bits unsure |
| 020 | 6DF5E5DF | 1844831711 | checksum | 0x6DF5E5DF | RDO checksum |
| 021 | 0C4F5000 | 206524416 | TI float | 6634.0 | Model number |
| 022 | 00000000 | 0 | unsigned integer | 0 | Option number reported by *OPT? |
| 023 | 00000009 | 9 | unsigned integer | HP6634B | Model-profile selector |
| 024 | 00000042 | 66 | ASCII code | 'B' | Model suffix used in identification |
| 025 | 28320006 | 674365446 | bit field | bit 1: Buffered measurement restricted = 1<br/>bit 2: DC:NEG calibration feature = 1<br/>bit 4: Voltage protection state command available = 0<br/>bit 5: Capacitive output type command available = 0<br/>bit 0: (unsure) = 0<br/>bit 3: (unsure) = 0<br/>bit 6: (unsure) = 0<br/>bit 7: (unsure) = 0<br/>bit 8: (unsure) = 0<br/>bit 9: (unsure) = 0<br/>bit 10: (unsure) = 0<br/>bit 11: (unsure) = 0<br/>bit 12: (unsure) = 0<br/>bit 13: (unsure) = 0<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 1<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 1<br/>bit 21: (unsure) = 1<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 1<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 1<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Model/feature flags |
| 026 | 064CC28F | 105693839 | TI float | 102.37999725341797 | Maximum voltage |
| 027 | 00030BE1 | 199649 | TI float | 1.023800015449524 | Maximum current |
| 028 | FA23D70A | 4196652810 | TI float | 0.019999999552965164 | Low current-measurement range upper bound |
| 029 | 065C0000 | 106692608 | TI float | 110.0 | Maximum overvoltage-protection level |
| 030 | 80000000 | 2147483648 | unsure | 0x80000000 | unsure |
| 031 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | Current level used during output initialization; exact role unsure |
| 032 | 000A000A | 655370 | bit field | bits [0-15]: Sequencer delay low = 10<br/>bits [16-31]: Sequencer delay high = 10 | Packed timing/delay parameters |
| 033 | 00D4812C | 13926700 | bit field | bits [0-11]: Voltage DAC reference 1 = 300<br/>bits [12-23]: Voltage DAC reference 2 = 3400<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed voltage-DAC calibration reference codes |
| 034 | 02EDD228 | 49140264 | bit field | bits [0-7]: Overvoltage DAC reference 1 = 40<br/>bits [8-15]: Overvoltage DAC reference 2 = 210<br/>bits [16-23]: DC:NEG DAC reference 1 = 237<br/>bits [24-31]: DC:NEG DAC reference 2 = 2 | Packed overvoltage and DC:NEG DAC calibration reference codes |
| 035 | 00D4812C | 13926700 | bit field | bits [0-11]: Current DAC reference 1 = 300<br/>bits [12-23]: Current DAC reference 2 = 3400<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed current-DAC calibration reference codes |
| 036 | 0001D995 | 121237 | bit field | bits [0-2]: Display format field 0 (meaning unsure) = 5<br/>bits [3-5]: Display format field 1 (meaning unsure) = 2<br/>bits [6-8]: Display format field 2 (meaning unsure) = 6<br/>bits [9-11]: Display format field 3 (meaning unsure) = 4<br/>bits [12-14]: Display format field 4 (meaning unsure) = 5<br/>bits [15-17]: Display format field 5 (meaning unsure) = 3<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Packed display-format precision fields |
| 037 | 00280A46 | 2624070 | unsure | 0x00280A46 | unsure |
| 038 | F99F000C | 4187947020 | unsure | 0xF99F000C | unsure |
| 039 | F603126F | 4127396463 | TI float | 0.0010000000474974513 | DAC calibration validation reference; exact role unsure |
| 040 | F903126F | 4177728111 | TI float | 0.00800000037997961 | *RST protection delay if feature set and status bit 3 clear |
| 041 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | *RST protection delay otherwise |
| 042 | F94CCCCD | 4182559949 | TI float | 0.012500000186264515 | Measurement histogram threshold |
| 043 | F786F694 | 4152817300 | TI float | -0.003800000064074993 | AC calibration reference; exact role unsure |
| 044 | DCD4E4FE | 3704939774 | checksum | 0xDCD4E4FE | RST checksum |
| 045 | 80000000 | 2147483648 | TI float | 0.0 | RST: immediate voltage |
| 046 | 80000000 | 2147483648 | TI float | 0.0 | RST: triggered voltage |
| 047 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | RST: immediate current |
| 048 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | RST: triggered current |
| 049 | 065C0000 | 106692608 | TI float | 110.0 | RST: voltage protection level |
| 050 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | RST: output protection delay |
| 051 | 00000000 | 0 | signed integer | 0 | RST: acquisition sweep offset points |
| 052 | 00000800 | 2048 | unsigned integer | 2048 | RST: acquisition sweep points |
| 053 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | RST: acquisition sweep time interval |
| 054 | 00000001 | 1 | unsigned integer | 1 | RST: voltage acquisition trigger count |
| 055 | 80000000 | 2147483648 | TI float | 0.0 | RST: voltage acquisition trigger hysteresis |
| 056 | 80000000 | 2147483648 | TI float | 0.0 | RST: voltage acquisition trigger level |
| 057 | 00000001 | 1 | unsigned integer | 1 | RST: current acquisition trigger count |
| 058 | 80000000 | 2147483648 | TI float | 0.0 | RST: current acquisition trigger hysteresis |
| 059 | 80000000 | 2147483648 | TI float | 0.0 | RST: current acquisition trigger level |
| 060 | 38050600 | 939853312 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 1<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | RST: packed state flags |
| 061 | 69ABACB1 | 1772858545 | checksum | 0x69ABACB1 | CONFIG checksum |
| 062 | 25100000 | 621805568 | bit field | bit 0: Stored *SRE reserved bit 0 = 0<br/>bit 1: Stored *SRE reserved bit 1 = 0<br/>bit 2: Stored *SRE reserved bit 2 = 0<br/>bit 3: Stored *SRE questionable status enable = 0<br/>bit 4: Stored *SRE message available enable = 0<br/>bit 5: Stored *SRE event status summary enable = 0<br/>bit 6: Stored *SRE reserved bit 6 = 0<br/>bit 7: Stored *SRE operation status enable = 0<br/>bit 8: Stored *ESE operation complete enable = 0<br/>bit 9: Stored *ESE reserved bit 1 = 0<br/>bit 10: Stored *ESE query error enable = 0<br/>bit 11: Stored *ESE device-dependent error enable = 0<br/>bit 12: Stored *ESE execution error enable = 0<br/>bit 13: Stored *ESE command error enable = 0<br/>bit 14: Stored *ESE reserved bit 6 = 0<br/>bit 15: Stored *ESE power-on event enable = 0<br/>bits [16-18]: Serial parity code = 0<br/>bits [19-23]: GPIB address = 2<br/>bits [24-27]: Serial baud rate code = 5<br/>bit 28: Interface selection = 0<br/>bit 29: *PSC = 1<br/>bit 30: Output power-on state = 0<br/>bit 31: SYST:LANG = 0 | Configuration: GPIB, serial settings, SRE, ESE, PSC and SYST:LANG |
| 063 | 00000030 | 48 | bit field | bits [0-2]: Serial flow control code = 0<br/>bits [3-5]: Remote inhibit mode = 6<br/>bit 6: Digital function = 0<br/>bit 7: COMP PON = 0<br/>bit 8: COMP RLYPON = 0<br/>bit 9: Stock configuration field (function unconfirmed) = 0<br/>bit 10: (unsure) = 0<br/>bit 11: (unsure) = 0<br/>bit 12: (unsure) = 0<br/>bit 13: (unsure) = 0<br/>bit 14: (unsure) = 0<br/>bit 15: (unsure) = 0<br/>bit 16: (unsure) = 0<br/>bit 17: (unsure) = 0<br/>bit 18: (unsure) = 0<br/>bit 19: (unsure) = 0<br/>bit 20: (unsure) = 0<br/>bit 21: (unsure) = 0<br/>bit 22: (unsure) = 0<br/>bit 23: (unsure) = 0<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 27: (unsure) = 0<br/>bit 28: (unsure) = 0<br/>bit 29: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | Configuration flags; bits 10-31: unsure in stock ROMs (not reserved) |
| 064 | 00000800 | 2048 | unsigned integer | 2048 | Front-panel acquisition sample count |
| 065 | F1444B1E | 4047784734 | TI float | 4.6799999836366624e-05 | Front-panel acquisition sample interval |
| 066 | 80000000 | 2147483648 | TI float | 0.0 | Calibration passcode |
| 067 | 6BF4ED31 | 1811213617 | checksum | 0x6BF4ED31 | STATE checksum |
| 068 | 80000000 | 2147483648 | TI float | 0.0 | State 0: immediate voltage |
| 069 | 80000000 | 2147483648 | TI float | 0.0 | State 0: triggered voltage |
| 070 | 80000000 | 2147483648 | TI float | 0.0 | State 0: immediate current |
| 071 | 80000000 | 2147483648 | TI float | 0.0 | State 0: triggered current |
| 072 | 065C0000 | 106692608 | TI float | 110.0 | State 0: voltage protection level |
| 073 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 0: output protection delay |
| 074 | 00000000 | 0 | signed integer | 0 | State 0: acquisition sweep offset points |
| 075 | 00000800 | 2048 | unsigned integer | 2048 | State 0: acquisition sweep points |
| 076 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 0: acquisition sweep time interval |
| 077 | 00000001 | 1 | unsigned integer | 1 | State 0: voltage acquisition trigger count |
| 078 | 80000000 | 2147483648 | TI float | 0.0 | State 0: voltage acquisition trigger hysteresis |
| 079 | 80000000 | 2147483648 | TI float | 0.0 | State 0: voltage acquisition trigger level |
| 080 | 00000001 | 1 | unsigned integer | 1 | State 0: current acquisition trigger count |
| 081 | 80000000 | 2147483648 | TI float | 0.0 | State 0: current acquisition trigger hysteresis |
| 082 | 80000000 | 2147483648 | TI float | 0.0 | State 0: current acquisition trigger level |
| 083 | 38070600 | 939984384 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 1<br/>bits [18-19]: Current detector mode = 1<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 0: packed state flags |
| 084 | 80000000 | 2147483648 | TI float | 0.0 | State 1: immediate voltage |
| 085 | 80000000 | 2147483648 | TI float | 0.0 | State 1: triggered voltage |
| 086 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 1: immediate current |
| 087 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 1: triggered current |
| 088 | 065C0000 | 106692608 | TI float | 110.0 | State 1: voltage protection level |
| 089 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 1: output protection delay |
| 090 | 00000000 | 0 | signed integer | 0 | State 1: acquisition sweep offset points |
| 091 | 00000800 | 2048 | unsigned integer | 2048 | State 1: acquisition sweep points |
| 092 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 1: acquisition sweep time interval |
| 093 | 00000001 | 1 | unsigned integer | 1 | State 1: voltage acquisition trigger count |
| 094 | 80000000 | 2147483648 | TI float | 0.0 | State 1: voltage acquisition trigger hysteresis |
| 095 | 80000000 | 2147483648 | TI float | 0.0 | State 1: voltage acquisition trigger level |
| 096 | 00000001 | 1 | unsigned integer | 1 | State 1: current acquisition trigger count |
| 097 | 80000000 | 2147483648 | TI float | 0.0 | State 1: current acquisition trigger hysteresis |
| 098 | 80000000 | 2147483648 | TI float | 0.0 | State 1: current acquisition trigger level |
| 099 | 38050600 | 939853312 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 1<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 1: packed state flags |
| 100 | 80000000 | 2147483648 | TI float | 0.0 | State 2: immediate voltage |
| 101 | 80000000 | 2147483648 | TI float | 0.0 | State 2: triggered voltage |
| 102 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 2: immediate current |
| 103 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 2: triggered current |
| 104 | 065C0000 | 106692608 | TI float | 110.0 | State 2: voltage protection level |
| 105 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 2: output protection delay |
| 106 | 00000000 | 0 | signed integer | 0 | State 2: acquisition sweep offset points |
| 107 | 00000800 | 2048 | unsigned integer | 2048 | State 2: acquisition sweep points |
| 108 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 2: acquisition sweep time interval |
| 109 | 00000001 | 1 | unsigned integer | 1 | State 2: voltage acquisition trigger count |
| 110 | 80000000 | 2147483648 | TI float | 0.0 | State 2: voltage acquisition trigger hysteresis |
| 111 | 80000000 | 2147483648 | TI float | 0.0 | State 2: voltage acquisition trigger level |
| 112 | 00000001 | 1 | unsigned integer | 1 | State 2: current acquisition trigger count |
| 113 | 80000000 | 2147483648 | TI float | 0.0 | State 2: current acquisition trigger hysteresis |
| 114 | 80000000 | 2147483648 | TI float | 0.0 | State 2: current acquisition trigger level |
| 115 | 38050600 | 939853312 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 1<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 2: packed state flags |
| 116 | 80000000 | 2147483648 | TI float | 0.0 | State 3: immediate voltage |
| 117 | 80000000 | 2147483648 | TI float | 0.0 | State 3: triggered voltage |
| 118 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 3: immediate current |
| 119 | FC51AC9B | 4233211035 | TI float | 0.10238000005483627 | State 3: triggered current |
| 120 | 065C0000 | 106692608 | TI float | 110.0 | State 3: voltage protection level |
| 121 | FC23D70A | 4230207242 | TI float | 0.07999999821186066 | State 3: output protection delay |
| 122 | 00000000 | 0 | signed integer | 0 | State 3: acquisition sweep offset points |
| 123 | 00000800 | 2048 | unsigned integer | 2048 | State 3: acquisition sweep points |
| 124 | F002DCBF | 4026719423 | TI float | 1.5600000551785342e-05 | State 3: acquisition sweep time interval |
| 125 | 00000001 | 1 | unsigned integer | 1 | State 3: voltage acquisition trigger count |
| 126 | 80000000 | 2147483648 | TI float | 0.0 | State 3: voltage acquisition trigger hysteresis |
| 127 | 80000000 | 2147483648 | TI float | 0.0 | State 3: voltage acquisition trigger level |
| 128 | 00000001 | 1 | unsigned integer | 1 | State 3: current acquisition trigger count |
| 129 | 80000000 | 2147483648 | TI float | 0.0 | State 3: current acquisition trigger hysteresis |
| 130 | 80000000 | 2147483648 | TI float | 0.0 | State 3: current acquisition trigger level |
| 131 | 38050600 | 939853312 | bit field | bit 0: Output enabled = 0<br/>bit 1: Discrete fault indicator enabled = 0<br/>bits [2-4]: Discrete fault indicator source = 0<br/>bits [5-7]: Transient trigger source = 0<br/>bit 8: Continuous initiation = 0<br/>bits [9-11]: Acquisition trigger source = 3<br/>bits [12-13]: Voltage acquisition trigger slope = 0<br/>bits [14-15]: Current acquisition trigger slope = 0<br/>bit 16: Current measurement range = 1<br/>bit 17: Current measurement autorange = 0<br/>bits [18-19]: Current detector mode = 1<br/>bit 20: Measurement function = 0<br/>bit 21: Overcurrent protection enabled = 0<br/>bit 22: Relay enabled = 0<br/>bit 23: Relay polarity = 0<br/>bit 27: Voltage protection enabled = 1<br/>bit 28: Acquisition window type = 1<br/>bit 29: Capacitive output type = 1<br/>bit 24: (unsure) = 0<br/>bit 25: (unsure) = 0<br/>bit 26: (unsure) = 0<br/>bit 30: (unsure) = 0<br/>bit 31: (unsure) = 0 | State 3: packed state flags |

