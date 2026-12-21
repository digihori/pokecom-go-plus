# Pokecom SC61 Player

Player runs pocket computer programs on a virtual device. Tap keys as you would on the original hardware. The interface follows your device language. Changing languages does not translate key legends, the LCD or your programs.

## Try the PC-1245 without a ROM

On Home, choose Try without a ROM on the PC-1245 card. Enter 1+2 and press ENTER. The LCD shows 3. Press the left arrow to recall your expression.

To try BASIC, switch to PRO, type 10 PRINT 7 and press ENTER. Switch back to RUN, type RUN and press ENTER. Use LIST to review a program and NEW to clear it. SHIFT followed by a key enters the symbol printed above it. BREAK stops execution.

The demo supports single-letter numeric and string variables, multiple statements per line and a subset of BASIC. Arrays and GOSUB/RETURN are unavailable. SC61860 routines can run in demo RAM but cannot call ROM functions. File operations are unavailable. Returning home clears the demo program, variables and RAM.

### BASIC in the demo

In RUN mode, enter calculations and assignments directly. Use A for a number or A$ for a string. Using both types with the same letter causes ERROR 9. CLEAR clears all variables. In a program you can use PRINT, INPUT, IF … THEN, IF … GOTO, GOTO, FOR … TO … STEP … NEXT and END.

Separate statements with a colon, as in 10 A=1:B=1. AND takes precedence over OR. Use parentheses to group conditions, as in IF X=1 AND (A=1 OR B=1) PRINT "YES".

PRINT "A=";A displays the items together. PRINT A,B uses two columns. INPUT A,B prompts for each value. INPUT "A?";A keeps the prompt while you type. INPUT "A?",A replaces it. Press SHIFT followed by 0 for π, P for a semicolon or O for a comma.

### Demo memory

POKE and PEEK use &C000–&C7FF and &F800–&F8FF. Writes elsewhere are ignored and reads return zero. BASIC lines are stored separately from demo RAM.

POKE &F800,&72,&7F,&7F,&6F,&42 writes consecutive bytes to display memory. Dots clear when the RUN prompt returns. CALL runs code in &C000–&C7FF. Leaving that range returns to BASIC. Use BRK or Esc to interrupt a loop.

## Set up a model

ROMs are not included. Open the ROM setup guide on Home for preparation instructions. Select a model, choose Install ROM and open a compatible pgrom package or supported legacy image. Tap Play to start. Use Settings → Manage ROMs to replace or delete a ROM.

The PC-1250/1251/1255, PC-1260/1261 and PC-1401/1402 series each share one ROM set. Choose a model from the series menu. Player remembers each selection and the Tiles or List layout. An asterisk marks the selected model. The device screen is landscape.

Use a 32 or 64 KiB flat image for PC-1245 or PC-1250/1251/1255. PC-1260/1261, PC-1350, PC-1401/1402 and PC-1450 accept 64 KiB images. Select the correct model before importing. Size alone does not identify it.

PC-1360, PC-1360K, PC-1460 and PC-1470U require a pgrom package created in Studio. PC-1360K needs its own package. For full kanji support, include all four 64 KiB kanji ROMs with selectors 0–3.

## Keep your work

Save important programs to files before switching models, replacing a ROM, deleting the active ROM, changing RAM settings or quitting. Player does not restore RAM and CPU state after the process exits. A ROM change affects every model sharing that ROM. Returning from Home to the same running model preserves RAM. Unlock RAM is off by default. The PC-1251, PC-1261 and PC-1401 series remember it per model. Changes take effect the next time you choose Play. Confirm the restart only after saving your work.

## CPU and operating modes

Tap RUNNING or PAUSED in the title bar to pause or resume the CPU. The Emulator controls menu also offers Run, Pause and Reset. Reset initializes the machine and restarts the CPU.

RUN and PRO are pocket computer modes. Use PRO to edit a program and RUN to execute it. Use the top button on the PC-1245, PC-125x and PC-126x series. Select RSV from Operating mode on models that support it. Other models use the device MODE, CAL/BASIC or AER keys. To run BASIC, enter RUN on the pocket computer.

## Display

In Display, toggle Full screen and Enlarge display independently. A check mark indicates an active option. Turn off Enlarge display to restore the keyboard. Both settings are saved.

In full screen, tap the LCD or swipe down from just inside the top edge to show the title bar. Tap the LCD again or wait about three seconds to hide it. The bar stays visible while a menu is open. To exit, choose Display → Full screen again.

On Android, swipe inward from the edge where the navigation bar normally appears to show it temporarily.

## Load and save

Choose Programs → Load to open a UTF-8 BASIC file (.bas) or machine code up to 2 MiB. A .dmp file must contain an addressed hex dump. An .ihx file must contain Intel HEX. A .hex file can contain either format.

Loading BASIC replaces the program. Machine code writes to the addresses in the file and can overwrite BASIC and its management data. Only writable RAM is accepted. Check the addresses for your model. After loading, the CPU resumes. Player does not automatically type RUN or jump to an entry address. Canceling a load or failing validation leaves the CPU paused.

Choose Save BASIC to save the current program. Choose Save machine code to export a DMP file. Enter four hexadecimal digits for each address. The end address is included. Equal addresses save one byte. Reading a range does not guarantee that it can be loaded back. For banked memory the current bank is saved.

On iPhone you can edit the file name before saving. The app adds .bas or .dmp automatically. Use the system file picker to select the destination. A successful save does not confirm that cloud synchronization has finished. Keep a separate copy of important files.

## Keyboard and game controllers

Connect keyboards and controllers in your device settings. A hardware keyboard uses physical positions. Left Control or F1 sends DEF, Escape sends BREAK and Backspace usually sends CLEAR. On PC-1470U, Backspace sends BS. On PC-1401/1402, F2 and F3 select CAL and BASIC. On PC-1350, PC-1360 and PC-1360K they select MODE and kana. PC-1360 and PC-1360K also use F4 for SML. PC-1360K uses F5–F9 for the kanji, script, accept, conversion and yen keys.

In Settings → Controller settings, enable the controller and choose a button to assign a key. The left stick follows the D-pad. The right stick directions are independent. Assignments are shared across models. Keys unavailable on the active model remain assigned. Input continues to work with the LCD enlarged. Release and press held controls again after a pause or menu.

PC-1360K displays the hiragana, katakana and inverted S indicators. BASIC text conversion supports the existing S2 character set. It does not convert full-width Japanese text.

## Sound and CPU speed

On Home, open Settings → Sound to enable buzzer audio. Use the device volume controls. Audio stops on Home, when paused or in the background. After an interruption, resume the CPU or turn sound off and on. On iPhone, silent mode is respected. Settings → CPU speed changes the speed relative to the selected model, including audio pitch and tempo.
