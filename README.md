# HP663xB-HP66332A-stuff
work on NVRAM and ROMs of the HPAK 663xB / 66332A (and other compatible models)


## NVRAM dump

`getnvram.py` dumps the full contents of the NVRAM. It is capable of printing a markdown report with explanations of all values stored.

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
No more need to enter the Output menu or enter the OUTP SCPI commands.

*TODO*
