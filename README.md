# HP663xB-HP66332A-stuff

Work on NVRAM and ROMs of the HPAK 663xB / 66332A (and other compatible models)

The HP/Agilent/Keysight 663xB and 66332A power supplies are quite popular because of their capability to source and sink current. With the relay option (opt 760) [see my version here](https://github.com/hb020/HP6632B_relay_board), they can even become 4 quadrant power supplies. 

This repository is about the reverse engineering and enhancing of the firmware.

There are 2 main firmwares:
* for the "System DC Power Supply" versions, like the 6631B, 6632B, 6633B, 6634B: latest official firmware is [A.01.04](FW/663xB_A.01.04.BIN)
* for the "Dynamic Measurement DC Source" versions, like the 66332A: latest official firmware is [A.01.03](FW/66332A-A.01.03.BIN)

These firmwares are also used on other PSUs from the same era:

* A.01.03:
  * HP66312A
  * HP66332A
  * HP6611C
  * HP66312J8
  * HP66308A
  * HP66311A
  * HP66311B
  * HP66312J9
  * HP66311J1
* A.01.04:
  * HP6611C
  * HP6612C
  * HP6613C
  * HP6614C
  * HP6631B
  * HP6632B
  * HP6633B
  * HP6634B

Not all support the same options, wattage or sink capabilities. It is possible to transform a 66332B into a 66332A, see [here](https://nicolas.tv/blog/6632b-to-66332a-mod).


## NVRAM dump

`getnvram.py` dumps the full contents of the NVRAM, with explanations of the contents; it is capable of printing a markdown report with explanations of all values stored.

Usage:
```text
usage: getnvram.py [-h] [-g GATEWAY_ADDRESS] [--bin] [gpib_address] [calibration_passcode]

Export the instrument's calibration data and other NVRAM contents.

positional arguments:
  gpib_address          GPIB address of the instrument. Default: 1
  calibration_passcode  numeric calibration passcode. Default: 0

options:
  -h, --help            show this help message and exit
  -g, --gateway-address GATEWAY_ADDRESS
                        IP address of the VXI-11.2 GPIB gateway. Default: 192.168.7.207
  --bin                 output the NVRAM data in binary format. Default: False
```

Example outputs are given in the `nvram_*.bin` and `nvram_*.md` files.

## Extended ROM

A new ROM with transparent support for option 760 (relay board), allowing easy control of the output voltage polarity via keyboard, knob or SCPI. 
No more need to enter the Output menu or enter the `OUTP` SCPI commands.

*TODO*

Untested alpha versions are available in the FW directory. Waiting for the ROMs to arrive......
