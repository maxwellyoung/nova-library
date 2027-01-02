/* The two Koma sleep clock faces, drawn the way DeskClock.java draws them on the handheld. */
(() => {
  "use strict";

  // Roboto digits at weights 900, 700 and 380, in thousandths of an em with the baseline at 0. Roboto is licensed under the SIL OFL.
  const DIGITS =  {
    900: ["M538 -420V-291Q538 -214 520 -157Q502 -101 469 -63Q436 -26 391 -8Q345 10 291 10Q247 10 208 -2Q170 -13 140 -37Q109 -61 87 -96Q65 -132 54 -180Q42 -229 42 -291V-420Q42 -498 60 -554Q78 -610 111 -647Q144 -685 189 -703Q235 -721 290 -721Q333 -721 371 -709Q409 -698 440 -674Q471 -650 492 -615Q514 -579 526 -531Q538 -482 538 -420ZM373 -271V-441Q373 -476 369 -501Q366 -526 359 -544Q352 -562 341 -573Q331 -583 318 -589Q305 -594 290 -594Q270 -594 255 -586Q239 -578 229 -560Q218 -542 212 -513Q207 -484 207 -441V-271Q207 -236 210 -210Q214 -185 221 -167Q228 -149 238 -138Q249 -127 262 -122Q275 -117 291 -117Q310 -117 325 -125Q340 -133 351 -151Q362 -168 367 -198Q373 -228 373 -271Z",
      "M408 -711V0H244V-525L82 -478V-603L393 -711Z",
      "M540 -127V0H44V-107L272 -348Q303 -382 321 -410Q340 -438 348 -460Q357 -482 357 -500Q357 -531 348 -552Q339 -573 322 -583Q304 -594 279 -594Q253 -594 234 -580Q215 -565 205 -540Q194 -514 194 -482H29Q29 -548 61 -602Q93 -656 150 -689Q208 -721 283 -721Q361 -721 415 -697Q468 -672 495 -626Q522 -580 522 -515Q522 -478 510 -444Q499 -410 477 -376Q455 -343 423 -308Q392 -272 352 -233L260 -127Z",
      "M194 -424H274Q305 -424 324 -435Q344 -446 354 -467Q364 -487 364 -515Q364 -536 355 -554Q346 -572 327 -583Q309 -594 280 -594Q260 -594 242 -586Q223 -578 211 -563Q199 -549 199 -528H34Q34 -588 68 -632Q101 -675 156 -698Q211 -721 274 -721Q350 -721 407 -698Q464 -675 496 -630Q528 -584 528 -518Q528 -481 511 -449Q494 -417 463 -393Q433 -368 391 -354Q350 -340 301 -340H194ZM194 -302V-384H301Q354 -384 398 -372Q442 -360 474 -336Q506 -313 523 -279Q540 -244 540 -200Q540 -150 520 -111Q500 -72 464 -45Q428 -18 379 -4Q331 10 274 10Q230 10 186 -2Q141 -14 104 -39Q68 -64 46 -104Q23 -143 23 -198H188Q188 -175 201 -157Q213 -139 234 -128Q255 -117 280 -117Q310 -117 331 -129Q353 -140 364 -160Q375 -179 375 -203Q375 -239 363 -261Q351 -282 328 -292Q306 -302 274 -302Z",
      "M550 -278V-151H39L29 -251L314 -711H444L303 -480L186 -278ZM479 -711V0H314V-711Z",
      "M185 -317 54 -348 97 -711H512V-583H231L215 -442Q227 -449 255 -458Q283 -468 317 -468Q370 -468 410 -452Q451 -436 479 -406Q508 -375 522 -331Q537 -286 537 -229Q537 -183 522 -140Q507 -98 476 -64Q446 -30 399 -10Q353 10 290 10Q242 10 197 -5Q152 -20 116 -47Q81 -75 60 -114Q39 -153 40 -202H205Q207 -176 217 -157Q228 -138 246 -128Q265 -117 289 -117Q313 -117 329 -127Q345 -137 354 -154Q364 -171 368 -193Q372 -215 372 -240Q372 -267 366 -288Q360 -309 348 -323Q336 -338 317 -346Q297 -354 271 -354Q235 -354 214 -342Q194 -330 185 -317Z",
      "M415 -721H441V-592H432Q385 -592 344 -579Q302 -565 271 -539Q240 -512 223 -472Q206 -431 206 -376V-252Q206 -218 211 -192Q217 -167 229 -150Q241 -134 258 -125Q275 -117 298 -117Q317 -117 333 -126Q350 -135 362 -151Q374 -167 380 -188Q386 -210 386 -235Q386 -263 379 -285Q373 -307 360 -322Q348 -337 330 -345Q313 -354 292 -354Q261 -354 240 -340Q218 -326 207 -304Q196 -283 196 -261L156 -301Q155 -330 167 -361Q180 -393 204 -419Q229 -446 265 -463Q302 -479 350 -479Q399 -479 436 -461Q474 -442 499 -409Q525 -376 538 -332Q551 -287 551 -235Q551 -183 533 -138Q515 -94 481 -61Q448 -27 403 -9Q357 10 303 10Q247 10 199 -10Q151 -29 116 -66Q81 -103 61 -156Q41 -209 41 -276V-336Q41 -428 71 -499Q101 -570 153 -620Q205 -669 272 -695Q340 -721 415 -721Z",
      "M538 -711V-623L272 0H99L365 -584H25V-711Z",
      "M538 -196Q538 -128 506 -82Q474 -36 418 -13Q362 10 291 10Q220 10 163 -13Q107 -36 74 -82Q42 -128 42 -196Q42 -242 60 -279Q79 -316 113 -342Q146 -368 192 -381Q237 -395 290 -395Q361 -395 417 -371Q473 -347 505 -302Q538 -258 538 -196ZM372 -209Q372 -238 362 -259Q352 -279 333 -290Q314 -300 290 -300Q265 -300 246 -290Q228 -279 217 -259Q207 -238 207 -209Q207 -181 217 -160Q228 -139 247 -128Q266 -117 291 -117Q315 -117 334 -128Q352 -139 362 -160Q372 -181 372 -209ZM523 -521Q523 -465 493 -424Q464 -382 411 -359Q359 -335 291 -335Q223 -335 170 -359Q117 -382 87 -424Q57 -465 57 -521Q57 -586 87 -631Q117 -675 169 -698Q222 -721 290 -721Q358 -721 411 -698Q463 -675 493 -631Q523 -586 523 -521ZM358 -512Q358 -538 351 -556Q343 -574 328 -584Q312 -594 290 -594Q268 -594 252 -584Q237 -575 229 -556Q222 -538 222 -512Q222 -487 229 -468Q237 -449 253 -438Q268 -427 291 -427Q313 -427 328 -438Q343 -449 351 -468Q358 -487 358 -512Z",
      "M148 -122H158Q207 -122 246 -133Q285 -144 312 -166Q340 -189 355 -225Q370 -262 370 -313V-460Q370 -495 364 -520Q358 -545 347 -562Q336 -578 320 -586Q305 -594 285 -594Q266 -594 251 -583Q236 -572 225 -554Q215 -536 209 -513Q204 -490 204 -467Q204 -441 210 -419Q215 -397 226 -381Q237 -364 254 -355Q271 -346 293 -346Q316 -346 332 -354Q349 -362 359 -375Q370 -389 375 -404Q380 -420 380 -435L428 -397Q428 -366 414 -336Q399 -306 375 -281Q350 -256 317 -242Q285 -227 249 -227Q200 -227 161 -244Q123 -261 95 -293Q68 -325 53 -369Q39 -413 39 -467Q39 -520 57 -565Q75 -611 108 -646Q142 -681 187 -701Q232 -721 287 -721Q338 -721 383 -702Q428 -683 462 -646Q496 -608 516 -554Q535 -500 535 -430V-374Q535 -298 517 -237Q498 -176 464 -130Q430 -83 383 -52Q336 -21 280 -6Q224 10 161 10H148Z"],
    700: ["M527 -418V-295Q527 -215 510 -157Q493 -99 461 -62Q429 -25 385 -8Q341 10 288 10Q245 10 208 -1Q171 -12 141 -36Q111 -59 90 -95Q69 -131 58 -181Q47 -231 47 -295V-418Q47 -498 64 -555Q81 -613 113 -649Q145 -686 189 -703Q233 -721 287 -721Q330 -721 367 -710Q404 -699 433 -676Q463 -653 484 -617Q505 -581 516 -532Q527 -482 527 -418ZM386 -276V-437Q386 -475 382 -504Q378 -533 370 -554Q361 -574 349 -586Q337 -599 321 -605Q306 -611 287 -611Q263 -611 244 -602Q226 -592 213 -572Q201 -552 194 -518Q187 -485 187 -437V-276Q187 -238 192 -208Q196 -179 204 -159Q213 -138 225 -125Q237 -112 253 -106Q269 -100 288 -100Q311 -100 329 -110Q348 -119 361 -140Q373 -161 380 -194Q386 -228 386 -276Z",
      "M391 -712V0H251V-550L82 -497V-608L377 -712Z",
      "M535 -110V0H49V-94L279 -340Q313 -379 333 -408Q354 -438 363 -462Q371 -486 371 -507Q371 -539 361 -562Q350 -586 329 -598Q308 -611 278 -611Q246 -611 223 -595Q200 -579 188 -552Q176 -524 176 -489H35Q35 -552 65 -605Q95 -658 150 -690Q206 -721 281 -721Q356 -721 408 -697Q459 -673 486 -628Q512 -583 512 -520Q512 -485 501 -451Q490 -418 469 -385Q448 -352 419 -318Q390 -285 354 -248L230 -110Z",
      "M193 -416H268Q304 -416 327 -429Q351 -442 362 -464Q374 -487 374 -517Q374 -545 363 -566Q353 -587 332 -599Q310 -611 277 -611Q252 -611 230 -601Q208 -591 194 -572Q181 -553 181 -527H40Q40 -585 71 -629Q103 -673 156 -697Q209 -721 273 -721Q346 -721 400 -698Q454 -675 484 -630Q515 -585 515 -519Q515 -485 499 -453Q484 -422 454 -397Q425 -372 384 -357Q342 -342 291 -342H193ZM193 -309V-383H291Q349 -383 393 -369Q437 -356 466 -331Q496 -307 511 -273Q526 -240 526 -199Q526 -149 507 -111Q488 -72 454 -45Q420 -18 374 -4Q328 10 274 10Q229 10 185 -3Q142 -15 107 -40Q72 -65 52 -104Q31 -142 31 -195H172Q172 -167 185 -146Q199 -125 223 -112Q247 -100 277 -100Q311 -100 335 -113Q359 -125 372 -148Q385 -170 385 -201Q385 -240 371 -263Q357 -287 331 -298Q304 -309 268 -309Z",
      "M547 -265V-155H34L28 -241L324 -711H436L315 -508L167 -265ZM466 -711V0H326V-711Z",
      "M181 -324 69 -351 110 -711H509V-597H225L207 -439Q222 -448 250 -457Q279 -467 315 -467Q366 -467 407 -451Q447 -434 475 -404Q503 -373 518 -329Q532 -284 532 -228Q532 -181 517 -138Q503 -95 473 -62Q444 -28 399 -9Q353 10 292 10Q246 10 203 -4Q161 -18 127 -44Q93 -71 72 -110Q52 -148 51 -197H191Q194 -167 207 -145Q220 -123 241 -112Q263 -100 291 -100Q318 -100 337 -110Q356 -121 368 -139Q380 -157 385 -182Q391 -207 391 -236Q391 -264 384 -288Q377 -311 363 -328Q349 -345 327 -354Q306 -364 277 -364Q238 -364 216 -351Q195 -339 181 -324Z",
      "M412 -718H432V-606H424Q368 -606 325 -589Q281 -573 251 -542Q221 -512 205 -469Q190 -426 190 -373V-255Q190 -216 197 -187Q205 -158 219 -139Q233 -120 253 -110Q273 -100 297 -100Q320 -100 339 -110Q357 -120 371 -138Q384 -156 392 -180Q399 -204 399 -233Q399 -262 392 -286Q384 -310 371 -328Q357 -346 338 -356Q318 -366 293 -366Q260 -366 235 -350Q210 -335 196 -311Q181 -287 181 -261L138 -288Q140 -326 154 -359Q169 -393 194 -419Q220 -445 256 -460Q292 -475 337 -475Q387 -475 425 -456Q463 -437 488 -404Q514 -371 527 -327Q539 -283 539 -234Q539 -183 522 -138Q505 -94 474 -61Q442 -27 398 -9Q354 10 300 10Q243 10 197 -11Q151 -32 118 -69Q85 -107 67 -159Q49 -210 49 -272V-327Q49 -413 74 -484Q99 -556 146 -608Q194 -661 261 -689Q328 -718 412 -718Z",
      "M532 -711V-635L257 0H108L383 -601H29V-711Z",
      "M528 -195Q528 -128 496 -82Q465 -36 411 -13Q356 10 288 10Q219 10 164 -13Q109 -36 78 -82Q46 -128 46 -195Q46 -240 64 -276Q82 -313 114 -339Q147 -365 191 -379Q235 -393 287 -393Q356 -393 411 -368Q465 -344 496 -299Q528 -255 528 -195ZM386 -204Q386 -237 374 -260Q361 -284 339 -297Q316 -310 287 -310Q257 -310 234 -297Q212 -284 199 -260Q187 -237 187 -204Q187 -172 199 -148Q212 -125 235 -113Q257 -100 288 -100Q318 -100 340 -113Q362 -125 374 -148Q386 -172 386 -204ZM513 -523Q513 -468 484 -426Q455 -385 404 -361Q353 -338 288 -338Q222 -338 171 -361Q119 -385 90 -426Q61 -468 61 -523Q61 -587 90 -631Q120 -675 171 -698Q222 -721 287 -721Q353 -721 404 -698Q455 -675 484 -631Q513 -587 513 -523ZM372 -516Q372 -545 362 -566Q352 -587 333 -599Q314 -611 287 -611Q260 -611 241 -600Q223 -588 213 -567Q202 -546 202 -516Q202 -487 213 -465Q223 -444 242 -432Q261 -419 288 -419Q315 -419 333 -432Q352 -444 362 -465Q372 -487 372 -516Z",
      "M148 -107H158Q216 -107 258 -121Q301 -136 328 -163Q355 -191 369 -230Q382 -270 382 -321V-456Q382 -494 374 -523Q367 -553 353 -572Q339 -592 321 -601Q302 -611 280 -611Q257 -611 239 -599Q221 -588 208 -568Q196 -549 189 -524Q183 -498 183 -471Q183 -444 189 -419Q195 -394 208 -375Q221 -357 240 -346Q259 -335 285 -335Q310 -335 329 -344Q349 -354 363 -370Q377 -385 385 -404Q392 -424 392 -443L439 -418Q439 -383 424 -350Q409 -317 383 -290Q357 -263 323 -247Q289 -231 250 -231Q200 -231 161 -249Q122 -267 96 -299Q69 -332 56 -376Q42 -419 42 -470Q42 -522 59 -567Q76 -612 107 -647Q139 -682 183 -701Q227 -721 281 -721Q336 -721 380 -700Q424 -679 456 -641Q488 -602 505 -549Q523 -496 523 -431V-382Q523 -313 508 -253Q493 -194 463 -146Q434 -98 390 -64Q346 -30 289 -11Q231 7 160 7H148Z"],
    380: ["M503 -413V-302Q503 -217 488 -157Q473 -98 444 -61Q415 -24 373 -7Q332 10 281 10Q240 10 205 -1Q170 -11 143 -34Q116 -57 96 -94Q77 -131 67 -182Q57 -234 57 -302V-413Q57 -499 72 -557Q88 -616 117 -652Q146 -688 187 -705Q228 -721 280 -721Q321 -721 356 -710Q391 -700 418 -678Q445 -656 464 -620Q483 -584 493 -533Q503 -481 503 -413ZM419 -289V-427Q419 -475 413 -512Q408 -548 396 -575Q385 -602 368 -619Q351 -636 329 -644Q307 -652 280 -652Q246 -652 220 -639Q194 -626 177 -599Q159 -572 150 -530Q141 -487 141 -427V-289Q141 -241 147 -204Q153 -167 164 -140Q176 -112 193 -95Q209 -77 231 -68Q254 -60 281 -60Q315 -60 341 -73Q367 -87 384 -115Q402 -143 410 -186Q419 -230 419 -289Z",
      "M353 -715V0H269V-610L84 -542V-618L339 -715Z",
      "M522 -69V0H61V-61L294 -321Q337 -369 361 -404Q385 -438 395 -465Q405 -493 405 -521Q405 -558 390 -587Q375 -616 346 -634Q318 -651 276 -651Q229 -651 196 -632Q164 -614 147 -580Q131 -546 131 -503H47Q47 -563 73 -612Q100 -662 151 -691Q202 -721 276 -721Q343 -721 391 -697Q438 -674 464 -631Q489 -588 489 -531Q489 -499 478 -467Q468 -435 449 -403Q431 -371 406 -340Q382 -309 355 -279L163 -69Z",
      "M192 -398H256Q304 -398 337 -414Q369 -430 385 -459Q401 -487 401 -522Q401 -564 387 -593Q373 -621 344 -636Q316 -651 272 -651Q232 -651 202 -636Q172 -620 155 -592Q137 -564 137 -525H54Q54 -580 81 -624Q108 -669 158 -695Q207 -721 272 -721Q336 -721 384 -698Q432 -675 459 -631Q485 -586 485 -520Q485 -493 473 -462Q460 -431 433 -405Q407 -379 366 -362Q324 -346 267 -346H192ZM192 -328V-379H267Q334 -379 378 -363Q422 -348 448 -321Q474 -295 485 -263Q497 -230 497 -197Q497 -148 480 -109Q463 -71 433 -44Q402 -17 362 -4Q321 10 273 10Q227 10 186 -3Q146 -16 114 -42Q83 -67 65 -104Q47 -141 47 -189H131Q131 -150 148 -121Q165 -92 198 -76Q230 -60 273 -60Q316 -60 347 -75Q378 -90 395 -120Q412 -150 412 -195Q412 -241 393 -270Q373 -300 338 -314Q303 -328 256 -328Z",
      "M539 -237V-168H27V-217L348 -711H417L339 -573L124 -237ZM437 -711V0H354V-711Z",
      "M169 -341 102 -358 138 -711H501V-633H209L187 -431Q206 -442 237 -453Q268 -463 308 -463Q357 -463 396 -446Q435 -430 463 -399Q491 -368 505 -324Q520 -281 520 -227Q520 -175 507 -132Q493 -89 465 -57Q438 -25 396 -8Q354 10 298 10Q255 10 217 -2Q178 -14 149 -39Q119 -63 100 -100Q81 -137 77 -187H157Q162 -145 180 -117Q199 -89 228 -74Q258 -60 298 -60Q331 -60 357 -71Q382 -83 400 -104Q417 -126 427 -156Q436 -187 436 -226Q436 -260 426 -290Q417 -319 398 -341Q379 -363 352 -375Q325 -388 290 -388Q243 -388 219 -375Q194 -362 169 -341Z",
      "M405 -713H413V-641H405Q334 -641 285 -618Q236 -595 206 -556Q176 -517 163 -466Q149 -416 149 -362V-258Q149 -211 161 -174Q172 -137 193 -111Q213 -86 239 -73Q265 -60 294 -60Q326 -60 351 -73Q376 -85 393 -108Q411 -130 420 -161Q429 -192 429 -228Q429 -261 421 -291Q413 -322 396 -345Q379 -369 354 -383Q329 -397 294 -397Q255 -397 222 -378Q188 -359 166 -329Q145 -298 142 -262L97 -263Q103 -316 122 -354Q140 -393 169 -418Q197 -443 232 -454Q268 -466 308 -466Q361 -466 399 -447Q438 -427 463 -394Q488 -360 500 -319Q512 -277 512 -232Q512 -182 498 -138Q484 -94 456 -61Q428 -27 387 -9Q347 10 294 10Q237 10 194 -13Q151 -36 122 -75Q94 -114 79 -162Q65 -210 65 -261V-307Q65 -386 81 -458Q97 -531 136 -588Q174 -646 240 -679Q306 -713 405 -713Z",
      "M516 -711V-664L220 0H131L427 -642H38V-711Z",
      "M507 -192Q507 -127 477 -82Q447 -37 396 -14Q345 10 281 10Q217 10 165 -14Q114 -37 84 -82Q55 -127 55 -192Q55 -234 71 -269Q87 -305 118 -331Q148 -357 189 -372Q230 -386 280 -386Q345 -386 396 -361Q448 -336 477 -292Q507 -248 507 -192ZM422 -193Q422 -234 404 -265Q386 -296 354 -314Q322 -331 280 -331Q237 -331 205 -314Q174 -296 156 -265Q138 -234 138 -193Q138 -151 156 -121Q173 -91 205 -75Q237 -60 281 -60Q324 -60 356 -75Q388 -91 405 -121Q422 -151 422 -193ZM490 -526Q490 -475 462 -433Q435 -392 388 -368Q340 -344 281 -344Q220 -344 172 -368Q125 -392 98 -433Q71 -475 71 -526Q71 -588 98 -632Q125 -675 173 -698Q220 -721 280 -721Q341 -721 388 -698Q435 -675 463 -632Q490 -588 490 -526ZM406 -525Q406 -562 390 -590Q374 -619 345 -635Q317 -651 280 -651Q243 -651 215 -636Q187 -621 171 -592Q155 -564 155 -525Q155 -487 171 -459Q187 -431 215 -416Q243 -400 281 -400Q318 -400 346 -416Q374 -431 390 -459Q406 -487 406 -525Z",
      "M149 -70H159Q237 -70 286 -92Q336 -114 363 -152Q390 -189 401 -238Q411 -286 411 -338V-445Q411 -495 400 -533Q389 -572 369 -598Q349 -624 324 -637Q298 -651 269 -651Q236 -651 211 -638Q185 -625 168 -601Q150 -578 141 -546Q132 -515 132 -479Q132 -446 140 -415Q148 -385 165 -360Q182 -336 207 -321Q232 -307 265 -307Q298 -307 326 -320Q354 -333 375 -354Q396 -376 409 -403Q421 -430 423 -459L463 -459Q463 -418 447 -378Q431 -339 403 -307Q374 -275 336 -256Q297 -237 252 -237Q200 -237 162 -257Q123 -278 98 -312Q73 -346 61 -388Q49 -430 49 -474Q49 -525 63 -570Q77 -614 105 -648Q133 -682 174 -702Q215 -721 269 -721Q329 -721 372 -697Q415 -673 442 -633Q469 -592 482 -541Q495 -490 495 -434V-396Q495 -340 487 -283Q480 -226 459 -175Q439 -123 401 -84Q364 -44 304 -21Q245 2 159 2H149Z"]
  };
  const GLYPH = {};
  for (const w of Object.keys(DIGITS)) GLYPH[w] = DIGITS[w].map(d => new Path2D(d));
  const ROLL = 820, ROLL_LAG = 70, FALL = 300, SETTLE = 130, HOUR_LAG = 110;
  const CHANGE = ROLL + 3 * ROLL_LAG;
  const EMBER = "#6B2412", EMBER_FLAP = [179, 74, 47], CREAM = [239, 236, 228], BLACK = [0, 0, 0];
  const clamp01 = v => Math.max(0, Math.min(1, v));
  const mix = (a, b, t) => `rgb(${a.map((v, i) => Math.round(v + (b[i] - v) * clamp01(t))).join(",")})`;
  const two = n => String(n).padStart(2, "0");
  const hour12 = h => h % 12 || 12;

  function glyph(ctx, weight, digit, x, base, k) {
    const path = new Path2D();
    path.addPath(GLYPH[weight][digit], new DOMMatrix([k, 0, 0, k, x, base]));
    ctx.fill(path);
  }

  // ---- Last Frame: the time as a window onto the last game played

  function drawFrame(ctx, W, H, s) {
    const adv = 579.6 * 0.97, inkTop = 721.2, drop = 9.8, left8 = 41.5, w8 = 496.1, h8 = inkTop + drop;
    const inkW = adv + w8, gapEm = h8 * 0.07;
    const k = Math.min(H * 0.9 / (h8 * 2 + gapEm), W * 0.84 / inkW);
    const bw = inkW * k, lineH = h8 * k, gap = gapEm * k, bh = lineH * 2 + gap;
    const x0 = (W - bw) / 2, y0 = (H - bh) / 2;
    const lines = t => [two(s.is24 ? t.h : hour12(t.h)), two(t.m)];
    const now = lines(s), was = s.was ? lines(s.was) : now;

    const pattern = picture => {
      const fill = ctx.createPattern(picture, "no-repeat");
      let scale = Math.max(bw / picture.width, bh / picture.height);
      if (s.scene.pixels && scale > 1) scale = Math.ceil(scale); // whole pixels, so none is fatter than its neighbour
      fill.setTransform(new DOMMatrix([scale, 0, 0, scale, W / 2 - picture.width * scale / 2, H / 2 - picture.height * scale / 2]));
      return fill;
    };
    const day = s.scene && pattern(s.scene.day), fire = s.scene && s.night > 0 && pattern(s.scene.fire);
    ctx.imageSmoothingEnabled = !(s.scene && s.scene.pixels);
    ctx.imageSmoothingQuality = "high";

    const numeral = (d, x, base) => {
      if (s.night > 0) { ctx.fillStyle = EMBER; glyph(ctx, 900, d, x, base, k); }
      if (s.night >= 1) return;
      const left = 1 - s.night * s.night, warm = clamp01(s.night * 1.5);
      ctx.globalAlpha = left;
      ctx.fillStyle = day || "#F2F3F5";
      glyph(ctx, 900, d, x, base, k);
      // Dusk: the picture warms to firelight, then sinks into the ember figures under it.
      if (fire) { ctx.globalAlpha = left * warm; ctx.fillStyle = fire; glyph(ctx, 900, d, x, base, k); }
      ctx.globalAlpha = 1;
    };

    for (let line = 0; line < 2; line++) {
      const top = y0 + line * (lineH + gap), base = top + lineH - drop * k;
      for (let i = 0; i < 2; i++) {
        const x = x0 - left8 * k + i * adv * k, a = was[line][i], b = now[line][i];
        if (a === b) { numeral(b, x, base); continue; }
        // The picture holds still while the figures roll past it, the last figure first, as a counter turns.
        const t = clamp01((s.since - (3 - line * 2 - i) * ROLL_LAG) / ROLL);
        const roll = t < 0.5 ? 4 * t * t * t : 1 - Math.pow(-2 * t + 2, 3) / 2, travel = lineH + gap;
        ctx.save();
        ctx.beginPath();
        ctx.rect(0, top - 2, W, lineH + 4);
        ctx.clip();
        numeral(a, x, base - travel * roll);
        numeral(b, x, base + travel * (1 - roll));
        ctx.restore();
      }
    }
  }

  // ---- Split-Flap: after Solari's Cifra 3. Two cards, bold hours, light minutes, no colon

  // 0 is standing, 180 is down. The leaf starts slowly, falls, then knocks once.
  function leafAngle(ms) {
    if (ms <= 0) return 0;
    if (ms < FALL) { const t = ms / FALL; return 180 * (0.12 * t + 0.88 * t * t * t); }
    const t = Math.min(1, (ms - FALL) / SETTLE);
    return 180 - 9 * Math.sin(Math.PI * t) * (1 - t);
  }

  const leafSheet = document.createElement("canvas");

  function drawFlap(ctx, W, H, s) {
    const u = Math.min(W / 1280, H / 960), cw = Math.round(584 * u), half = Math.round(320 * u), gap = Math.round(12 * u);
    const xs = [Math.round(W / 2 - cw - gap / 2), Math.round(W / 2 + gap / 2)], cy = Math.round(H / 2), night = s.night;
    const cards = t => [String(s.is24 ? two(t.h) : hour12(t.h)), two(t.m), s.is24 ? "" : t.h < 12 ? "AM" : "PM"];
    const now = cards(s), was = s.was ? cards(s.was) : now;

    // One half of a card, flat on. The hinge is at y = 0 in this space, so the upper half runs to -half.
    const drawHalf = (c, text, tag, which, top, shade) => {
      const r = 11 * u, slit = Math.max(1, 2.5 * u) / 2;
      c.save();
      c.beginPath();
      if (top) c.rect(0, -half, cw, half - slit); else c.rect(0, slit, cw, half - slit);
      c.clip();
      const body = c.createLinearGradient(0, top ? -half : 0, 0, top ? 0 : half);
      body.addColorStop(0, mix(top ? [29, 29, 31] : [17, 17, 19], BLACK, night));
      body.addColorStop(1, mix([22, 22, 24], BLACK, night));
      c.fillStyle = body;
      c.beginPath(); c.roundRect(0, -half, cw, half * 2, r); c.fill();

      // Every pair stands where 00 would, so a 1 doesn't push its neighbour about. A lone hour takes the units place.
      const weight = which ? 380 : 700, adv = (which ? 560.5 : 573.7) - 45, lo = which ? 56.6 : 46.6, hi = which ? 503.5 : 527.2;
      const k = half * 2 * 0.56 / 730.5, seam = 44 * u, base = (730.5 / 2 - 9.8) * k;
      let x = which ? seam - lo * k : cw - seam - (adv + hi) * k;
      if (text.length === 1) x += adv * k;
      c.fillStyle = mix(CREAM, EMBER_FLAP, night);
      for (const d of text) { glyph(c, weight, d, x, base, k); x += adv * k; }
      if (tag && night < 1) {
        c.globalAlpha = 1 - night;
        c.font = `500 ${34 * u}px Roboto, system-ui, sans-serif`;
        c.fillText(tag, 30 * u, -half + 54 * u);
        c.globalAlpha = 1;
      }
      if (!top && night < 1) {
        // The upper leaf stands proud, so it throws a thin shadow over the top of the lower one.
        const reach = (11 + 200 * shade) * u, dark = (60 + 140 * shade) / 255 * (1 - night), g = c.createLinearGradient(0, 0, 0, reach);
        g.addColorStop(0, `rgba(0,0,0,${dark})`); g.addColorStop(1, "rgba(0,0,0,0)");
        c.fillStyle = g; c.fillRect(0, 0, cw, reach);
      }
      if (top && night < 1) {
        const g = c.createLinearGradient(0, -half, 0, -half + r * 1.4);
        g.addColorStop(0, `rgba(255,255,255,${60 / 255 * (1 - night)})`); g.addColorStop(1, "rgba(255,255,255,0)");
        c.strokeStyle = g; c.lineWidth = Math.max(0.8, 1.6 * u);
        c.beginPath(); c.roundRect(0.8 * u, -half + 0.8 * u, cw - 1.6 * u, half * 2, r); c.stroke();
      }
      c.restore();
    };

    const angles = [0, 1].map(i => {
      const at = s.since - (i ? 0 : HOUR_LAG);
      const changed = s.was && (was[i] !== now[i] || (!i && was[2] !== now[2]));
      return changed && at < FALL + SETTLE ? leafAngle(at) : -1;
    });

    // Both cards at rest first, then whatever is moving: a falling leaf passes in front of its neighbour.
    for (let i = 0; i < 2; i++) {
      ctx.save();
      ctx.translate(xs[i], cy);
      for (let n = 3; n >= 1; n--) {
        const inset = (n * 2 - 1) * u;
        ctx.beginPath(); ctx.roundRect(inset, 0, cw - inset * 2, half + n * 6 * u, 11 * u);
        ctx.fillStyle = mix([[25, 25, 27], [19, 19, 21], [13, 13, 14]][n - 1], BLACK, night); ctx.fill();
        ctx.strokeStyle = "#000"; ctx.lineWidth = Math.max(0.6, 1.2 * u); ctx.stroke();
      }
      const deg = angles[i], turning = deg >= 0;
      drawHalf(ctx, now[i], i ? "" : now[2], i, true, 0);
      drawHalf(ctx, turning ? was[i] : now[i], i ? "" : turning ? was[2] : now[2], i, false, deg > 20 ? Math.sin(Math.PI * Math.min(1, (deg - 20) / 160)) : 0);
      ctx.restore();
    }
    for (let i = 0; i < 2; i++) {
      const deg = angles[i];
      if (deg >= 0) {
        const front = deg < 90, c = leafSheet.getContext("2d");
        leafSheet.width = cw; leafSheet.height = half;
        c.translate(0, front ? half : 0);
        drawHalf(c, front ? was[i] : now[i], i ? "" : front ? was[2] : now[2], i, front, 0);
        // The leaf turns away from the light on the way down and back into it as it lands.
        c.globalCompositeOperation = "source-atop";
        c.fillStyle = `rgba(0,0,0,${(front ? 150 : deg > 165 ? 50 : 120) / 255 * Math.sin(deg * Math.PI / 180)})`;
        c.fillRect(0, -half, cw, half * 2);
        // Canvas has no perspective, but a hinge lying flat only ever scales whole rows, so lay the leaf down row by row.
        const a = (front ? deg : 180 - deg) * Math.PI / 180, cos = Math.max(0.0001, Math.cos(a)), sin = Math.sin(a), D = 7920 * Math.max(0.2, u);
        const end = half * cos * D / (D - half * sin);
        ctx.imageSmoothingEnabled = true;
        ctx.imageSmoothingQuality = "high";
        for (let e = 0; e < end; e++) {
          const e1 = Math.min(end, e + 1), d0 = e * D / (cos * D + e * sin), d1 = Math.min(half, e1 * D / (cos * D + e1 * sin));
          const grow = D / (D - (d0 + d1) / 2 * sin), w = cw * grow;
          ctx.drawImage(leafSheet, 0, front ? half - d1 : d0, cw, Math.max(0.01, d1 - d0), xs[i] + (cw - w) / 2, front ? cy - e1 : cy + e, w, e1 - e);
        }
      }
      // The slit, and the notches where the leaves hang on the drum.
      ctx.fillStyle = "#000";
      ctx.fillRect(xs[i], cy - 1.5 * u, cw, 3 * u);
      ctx.fillRect(xs[i], cy - 17 * u, 9 * u, 34 * u);
      ctx.fillRect(xs[i] + cw - 9 * u, cy - 17 * u, 9 * u, 34 * u);
    }
  }

  // ---- The picture: bars trimmed, tones stretched, nothing left at black (DeskClock.grade and Prefs)

  function grade(image) {
    const w = image.naturalWidth, h = image.naturalHeight, src = document.createElement("canvas");
    src.width = w; src.height = h;
    const c = src.getContext("2d", { willReadFrequently: true });
    c.drawImage(image, 0, 0);
    const px = c.getImageData(0, 0, w, h).data, y = new Uint8Array(w * h);
    for (let i = 0; i < y.length; i++) y[i] = (px[i * 4] * 54 + px[i * 4 + 1] * 183 + px[i * 4 + 2] * 19) >> 8;

    let l = 0, t = 0, r = w, b = h;
    const dark = (from, to, step) => { let lit = 0; for (let i = from; i < to; i += step) if (y[i] > 18) lit++; return lit * 50 < (to - from) / step; };
    while (t < b && dark(t * w, t * w + w, 1)) t++;
    while (b > t && dark((b - 1) * w, b * w, 1)) b--;
    while (l < r && dark(t * w + l, b * w, w)) l++;
    while (r > l && dark(t * w + r - 1, b * w, w)) r--;

    // The numerals make a tall block. Cut the picture to that shape around whatever has the most going on.
    const want = Math.round((b - t) * 0.79), span = r - l;
    if (span > want) {
      const sum = [0];
      for (let q = 0; q < span; q++) {
        let e = 0;
        for (let p = t + 1; p < b; p++) {
          const i = p * w + l + q;
          e += Math.abs(y[i] - y[i - w]) + (q ? Math.abs(y[i] - y[i - 1]) : 0);
        }
        sum.push(sum[q] + e);
      }
      let best = (span - want) >> 1, top = sum[best + want] - sum[best];
      const slack = Math.max(1, (span - want) / 2);
      for (let q = 0; q + want <= span; q++) {
        const off = Math.abs(q - (span - want) / 2) / slack, score = (sum[q + want] - sum[q]) * (1 - 0.3 * off * off);
        if (score > top) { top = score; best = q; }
      }
      l += best; r = l + want;
    }

    const cw = r - l, ch = b - t, hist = new Array(256).fill(0);
    for (let p = t; p < b; p++) for (let q = l; q < r; q++) hist[y[p * w + q]]++;
    const at = f => { const need = Math.floor(cw * ch * f); let seen = 0; for (let i = 0; i < 256; i++) { seen += hist[i]; if (seen > need) return i; } return 255; };
    const lo = at(0.02), range = Math.max(48, at(0.98) - lo), mid = Math.max(0.06, Math.min(0.94, (at(0.5) - lo) / range));
    const gamma = Math.max(0.45, Math.min(1.35, Math.log(0.46) / Math.log(mid)));
    const tone = hist.map((_, i) => 255 * (0.38 + 0.52 * Math.pow(clamp01((i - lo) / range), gamma)));

    // Shadows get the picture's own cast, so they glow instead of going grey.
    let cr = 1, cg = 1, cb = 1;
    for (let i = 0; i < y.length; i += 7) {
      const R = px[i * 4], G = px[i * 4 + 1], B = px[i * 4 + 2], k = (Math.max(R, G, B) - Math.min(R, G, B)) / 255;
      cr += R * k; cg += G * k; cb += B * k;
    }
    const lum = 0.2126 * cr + 0.7152 * cg + 0.0722 * cb;
    const cast = [0.45 + 0.55 * Math.min(2, cr / lum), 0.45 + 0.55 * cg / lum, 0.45 + 0.55 * Math.min(2, cb / lum)];

    const make = () => { const k = document.createElement("canvas"); k.width = cw; k.height = ch; return k; };
    const day = make(), fire = make(), dayPx = new ImageData(cw, ch), firePx = new ImageData(cw, ch);
    for (let p = 0; p < ch; p++) {
      for (let q = 0; q < cw; q++) {
        const i = (p + t) * w + q + l, o = (p * cw + q) * 4, k = tone[y[i]] / Math.max(y[i], 40), add = tone[y[i]] - y[i] * k;
        for (let n = 0; n < 3; n++) dayPx.data[o + n] = px[i * 4 + n] * k + add * cast[n];
        const v = 0.2126 * dayPx.data[o] + 0.7152 * dayPx.data[o + 1] + 0.0722 * dayPx.data[o + 2];
        firePx.data[o] = v * 0.62; firePx.data[o + 1] = v * 0.24; firePx.data[o + 2] = v * 0.13;
        dayPx.data[o + 3] = firePx.data[o + 3] = 255;
      }
    }
    day.getContext("2d").putImageData(dayPx, 0, 0);
    fire.getContext("2d").putImageData(firePx, 0, 0);
    return { day, fire, pixels: cw <= 400 };
  }

  const scenes = new Map();

  window.KomaClock = {
    CHANGE,
    /** A graded picture for Last Frame, or null if it can't be read (a page opened from disk, a failed load). */
    scene(url) {
      if (!scenes.has(url)) {
        scenes.set(url, new Promise(resolve => {
          const image = new Image();
          image.onload = () => { try { resolve(grade(image)); } catch { resolve(null); } };
          image.onerror = () => resolve(null);
          image.src = url;
        }));
      }
      return scenes.get(url);
    },
    /** state: face, h, m, is24, was ({h, m} or null), since (ms since the change), night (0 to 1), scene. */
    paint(canvas, state) {
      const ctx = canvas.getContext("2d");
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.globalAlpha = 1;
      ctx.fillStyle = "#000";
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      (state.face === "flap" ? drawFlap : drawFrame)(ctx, canvas.width, canvas.height, state);
    }
  };
})();
